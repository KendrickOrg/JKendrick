"""Check that a change of JKendrick leaves its bytecode the same, modulo declared renames.

Usage (from the root of the repository):
    python -I tools/refactoring-proofs/same_bytecode.py --base BASE [--at REVISION] [RENAMES]

Before committing a change, give --base HEAD without --at: the working tree, with its uncommitted
and untracked files, is then built in place (its target/ is rebuilt) and its tests run. To
recheck a commit, give it as --at and its parent as --base. Each revision is built in a temporary
git worktree, which is removed at the end. The script needs git, the JDK (javap from
$JAVA_HOME/bin, else from the PATH) and Maven, which it runs offline.

The script runs javap -c -p -constants on every main and test class of both builds, applies the
renames to the base's text, and reports the classes whose text still differs. It also compares
the String entries of each class's constant pool (javap -v): javap -c shows the strings loaded by
ldc but not the recipes of makeConcatWithConstants (Java 9 and later), which hold the literal parts
of a concatenation with a variable. Line numbers and the names of local variables are not
compared. A change of layout or of a comment, or a declared rename, thus leaves no difference;
any other change of the code leaves one.

RENAMES has one rename per line (blank lines and # comments ignored):
    field OWNER OLD NEW, e.g. field jKendrick/model/GroundModel model composed
    method OWNER OLD NEW, e.g. method jKendrick/model/Context withEnv withVariableValues
    class OLD NEW, e.g. class jKendrick/model/Compiled$Const jKendrick/model/Compiled$Constant
The owner is the class whose bytecode references name the member (javac uses the static type of
the qualifier, so a field reached through a subclass is listed under that subclass too). A local
variable captured by an anonymous class is a synthetic field of that class: declare its rename as
field jKendrick/model/Evaluator$1 val$ctx val$context.

It exits with 1 if a class differs, else with 0.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile

SKIP = re.compile(r"^(Classfile|  Last modified|  SHA-256|Compiled from)")
STRING_ENTRY = re.compile(r"^\s*#\d+ = String\s+#\d+\s+// (.*)$")
JAVA_HOME = os.environ.get("JAVA_HOME")
JAVAP = os.path.join(JAVA_HOME, "bin", "javap") if JAVA_HOME else "javap"
# a list of arguments runs without a shell: resolve mvn.cmd on Windows
MAVEN = shutil.which("mvn") or "mvn"


def run(command, cwd=None):
    """Run a command (a list of arguments) and return its completed process."""
    return subprocess.run(command, cwd=cwd, capture_output=True, text=True, encoding="utf-8",
                          errors="replace")


def javap_output(options, path):
    result = run([JAVAP, *options, path])
    if result.returncode != 0 or not result.stdout:
        sys.exit("javap failed on " + path + ": " + result.stderr.strip())
    return result.stdout


def code_text(path):
    """The code of a class as javap -c prints it, without what depends on the build."""
    lines = (line for line in javap_output(["-c", "-p", "-constants"], path).splitlines()
             if not SKIP.match(line))
    # constant-pool indices (#123) depend on how many distinct names the pool holds; the
    # resolved member follows in the // comment, which is compared (javap pads the comment
    # column after the index, so runs of spaces are squeezed too)
    return "\n".join(re.sub(r" +", " ", re.sub(r"#\d+(,\d+)?", "#", line)) for line in lines)


def string_constants(path):
    """The String entries of the constant pool, sorted."""
    lines = javap_output(["-v", "-p"], path).splitlines()
    return sorted(match.group(1) for match in map(STRING_ENTRY.match, lines) if match)


def read_renames(path):
    """The renames as (kind, owner, old, new) tuples; the owner of a class rename is None."""
    renames = []
    if not path:
        return renames
    with open(path, encoding="utf-8") as file:
        for number, line in enumerate(file, 1):
            fields = line.split("#", 1)[0].split()
            if not fields:
                continue
            if fields[0] in ("field", "method") and len(fields) == 4:
                renames.append(tuple(fields))
            elif fields[0] == "class" and len(fields) == 3:
                renames.append(("class", None, fields[1], fields[2]))
            else:
                sys.exit(f'{path}:{number}: expected "field|method OWNER OLD NEW" or '
                         '"class OLD NEW"')
    return renames


def apply_renames(text, own_class, renames):
    """Rewrite the base's javap text of class own_class (internal name) with the renames."""
    for kind, owner, old, new in renames:
        if kind == "class":
            for old_name, new_name in ((old, new), (old.replace("/", "."), new.replace("/", "."))):
                text = re.sub(re.escape(old_name) + r"(?![A-Za-z0-9_])", new_name, text)
            continue
        reference = "Field" if kind == "field" else "(?:Method|InterfaceMethod)"
        descriptor = r"(?!\()" if kind == "field" else r"(?=\()"
        # qualified references from any class: // Field owner.old:desc, // Method owner.old:(desc
        text = re.sub(r"(// " + reference + r" )" + re.escape(owner + "." + old) + ":" + descriptor,
                      r"\g<1>" + owner + "." + new + ":", text)
        if own_class == owner:
            # unqualified references inside the owner
            text = re.sub(r"(// " + reference + r" )" + re.escape(old) + ":" + descriptor,
                          r"\g<1>" + new + ":", text)
            # declarations: '  ... old;' or '  ... old = constant;' (field), '  ... old(' (method)
            if kind == "field":
                text = re.sub(r"(?m)^( [^\n(]*\s)" + re.escape(old) + r"( = [^\n]*)?;$",
                              r"\g<1>" + new + r"\g<2>;", text)
            else:
                text = re.sub(r"(?m)^( [^\n]*\s)" + re.escape(old) + r"\(",
                              r"\g<1>" + new + "(", text)
                text = text.replace("lambda$" + old + "$", "lambda$" + new + "$")
    return text


def class_files(root):
    """The .class files under root, keyed by internal name (jKendrick/model/Concern$Builder)."""
    result = {}
    for directory, _, file_names in os.walk(root):
        for file_name in file_names:
            if file_name.endswith(".class"):
                path = os.path.join(directory, file_name)
                result[os.path.relpath(path, root).replace("\\", "/")[:-len(".class")]] = path
    return result


def test_counts(checkout):
    """The numbers of tests, failures and errors in the surefire reports."""
    tests = failures = errors = 0
    reports = os.path.join(checkout, "target", "surefire-reports")
    for file_name in os.listdir(reports):
        if file_name.endswith(".txt"):
            with open(os.path.join(reports, file_name), encoding="utf-8") as file:
                match = re.search(r"Tests run: (\d+), Failures: (\d+), Errors: (\d+)", file.read())
            if match:
                tests += int(match.group(1))
                failures += int(match.group(2))
                errors += int(match.group(3))
    return tests, failures, errors


def build(checkout, with_tests):
    """A clean offline build of the checkout, with its tests or without."""
    command = [MAVEN, "-B", "-q", "-o", "clean", "package"]
    if not with_tests:
        command.append("-DskipTests")
    result = run(command, checkout)
    if result.returncode != 0:
        output = (result.stdout + result.stderr)[-4000:]
        sys.exit("BUILD OR TESTS FAILED in " + checkout + "\n" + output)


def add_worktree(repository, revision, parent):
    """A detached worktree of revision in a new folder of parent."""
    path = os.path.join(parent, re.sub(r"[^A-Za-z0-9_.-]", "_", revision))
    result = run(["git", "-C", repository, "worktree", "add", "--detach", path, revision])
    if result.returncode != 0:
        sys.exit(result.stderr.strip())
    return path


def remove_worktree(repository, path):
    result = run(["git", "-C", repository, "worktree", "remove", "--force", path])
    if result.returncode != 0:
        print("warning: could not remove the worktree " + path + ": " + result.stderr.strip())
        run(["git", "-C", repository, "worktree", "prune"])


def compare(base, checkout, renames):
    """Print each class that differs; return the numbers of classes compared and differing."""
    class_renames = {old: new for kind, _, old, new in renames if kind == "class"}
    compared = differ = 0
    for directory in ("classes", "test-classes"):
        base_classes = class_files(os.path.join(base, "target", directory))
        new_classes = class_files(os.path.join(checkout, "target", directory))
        renamed = {}
        for name, path in base_classes.items():
            target = name
            for old_name, new_name in class_renames.items():
                if name == old_name or name.startswith(old_name + "$"):
                    target = new_name + name[len(old_name):]
            renamed[target] = (name, path)
        for name in sorted(set(renamed) | set(new_classes)):
            compared += 1
            if name not in renamed or name not in new_classes:
                differ += 1
                side = "checkout" if name in new_classes else "base"
                print("ONLY IN", side, directory + "/" + name)
                continue
            base_name, base_path = renamed[name]
            base_code = apply_renames(code_text(base_path), base_name, renames)
            if base_code != code_text(new_classes[name]):
                differ += 1
                print("DIFF", directory + "/" + name)
            elif string_constants(base_path) != string_constants(new_classes[name]):
                differ += 1
                print("DIFF (string constants)", directory + "/" + name)
    return compared, differ


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--base", required=True, help="the revision before the change")
    parser.add_argument("--at", help="the revision to check (default: the working tree)")
    parser.add_argument("renames", nargs="?", help="the file of declared renames")
    args = parser.parse_args()
    repository = run(["git", "rev-parse", "--show-toplevel"]).stdout.strip()
    renames = read_renames(args.renames)
    parent = tempfile.mkdtemp(prefix="same-bytecode-")
    worktrees = []
    try:
        base = add_worktree(repository, args.base, parent)
        worktrees.append(base)
        build(base, with_tests=False)
        if args.at:
            checkout = add_worktree(repository, args.at, parent)
            worktrees.append(checkout)
        else:
            checkout = repository
        build(checkout, with_tests=True)
        print("tests %d, failures %d, errors %d" % test_counts(checkout))
        compared, differ = compare(base, checkout, renames)
        print(compared, "classes compared,", differ,
              "differ (code and string constants, modulo the declared renames)")
    finally:
        for worktree in worktrees:
            remove_worktree(repository, worktree)
        shutil.rmtree(parent, ignore_errors=True)
    sys.exit(1 if differ else 0)


if __name__ == "__main__":
    main()
