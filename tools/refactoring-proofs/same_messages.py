"""Check that a rewrite of the error messages of JKendrick leaves every message the same.

Usage (from the root of the repository):
    python -I tools/refactoring-proofs/same_messages.py [--base BASE] [--checkout CHECKOUT]
                                                        [--across FOLDER]

The working tree of CHECKOUT (default: the current directory, the repository or a worktree of it)
is compared with the revision BASE (default: HEAD). Before committing a change, run it with no
option. To recheck step 2d (commit 66ce6ca) after its commit, give a worktree of 66ce6ca as
CHECKOUT and b256bf2 as BASE.

A site is a place of src/main/java that raises an error or gives a warning: new SemanticException(,
new KendrickSyntaxException(, new IllegalArgumentException(, new IllegalStateException( or
warnings.add( (the sites of GoldenMessagesCoverageTest). By default the sites of each file are
compared in order, file by file. With --across FOLDER, the sites of all the .java files of FOLDER
are compared as a multiset, whatever file each is in: use it when a change moves code between files.

The message argument of a site is read as a sequence of literal pieces and expressions:
- a concatenation a + b + c is the sequence of its operands;
- a template "...%s...".formatted(x, y), or ("..." + "...").formatted(x, y), is the template cut
  at each %s with the arguments in between.
Adjacent literals are merged, empty ones dropped, expressions compared with their whitespace
removed and their outer parentheses stripped. Two equal sequences build the same string: %s
formats an argument with String.valueOf, which is what + does. The script also requires that the
templates contain no format specifier other than %s and no %%, and that the rest of the statement
(such as .at(node)) is unchanged. A concatenation whose first two operands are both expressions is
flagged: Java may add them as numbers.

What the script does not see, to check by hand:
- the types: %s differs from + for an argument that implements java.util.Formattable, and for a
  lone reference array, spread as the varargs;
- a message built outside a site, in a local variable passed to the site or added to another list
  than warnings. The script lists every new or changed .formatted( or String.format( outside a site
  as "not read"; the golden test of the messages pins those a script can reach.

It prints each problem and exits with 1 if there is one, else with 0.
"""
import argparse
import collections
import itertools
import os
import re
import subprocess
import sys

SITE = re.compile(r"new (SemanticException|KendrickSyntaxException|IllegalArgumentException|"
                  r"IllegalStateException)\(|warnings\.add\(")
TEMPLATE_CALL = re.compile(r"\.formatted\(|String\.format\(")
LITERAL = re.compile(r'"((?:\\.|[^"\\])*)"')

Site = collections.namedtuple("Site", "line argument rest start end")


def skip_literal(text, i):
    """The index just after the string literal that starts at i."""
    match = LITERAL.match(text, i)
    return match.end() if match else i + 1


def statement_end(text, i):
    """The index of the semicolon that ends the statement containing i."""
    while i < len(text) and text[i] != ";":
        i = skip_literal(text, i) if text[i] == '"' else i + 1
    return i


def matching_paren(text, i):
    """The index of the parenthesis closing the one opened just before i."""
    depth = 1
    while i < len(text):
        char = text[i]
        if char == '"':
            i = skip_literal(text, i)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
            if depth == 0:
                return i
        i += 1
    raise ValueError("unbalanced parentheses")


def split_top(text, separator):
    """Split at separator outside literals, parentheses, brackets and braces (not generics: a
    comma in explicit type arguments gives a false alarm, never a false proof)."""
    parts, depth, start, i = [], 0, 0, 0
    while i < len(text):
        char = text[i]
        if char == '"':
            i = skip_literal(text, i)
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif char == separator and depth == 0:
            parts.append(text[start:i])
            start = i + 1
        i += 1
    parts.append(text[start:])
    return [part.strip() for part in parts]


def strip_parens(expression):
    while (expression.startswith("(") and expression.endswith(")")
           and matching_paren(expression, 1) == len(expression) - 1):
        expression = expression[1:-1].strip()
    return expression


def squeezed(text):
    return re.sub(r"\s+", "", text)


def is_literal(token):
    return LITERAL.fullmatch(token) is not None


def literal_body(token):
    """The text between the quotes, escapes kept: literals are compared as source."""
    return LITERAL.fullmatch(token).group(1)


def template_pieces(template_source, arguments_source, problems, where):
    """A template "...%s..." or ("..." + "..."), cut at each %s with the arguments in between."""
    tokens = split_top(strip_parens(template_source), "+")
    if not all(is_literal(token) for token in tokens):
        problems.append(where + ": a template that is not made of literals only")
        return None
    template = "".join(literal_body(token) for token in tokens)
    if re.search(r"%(?!s)", template):
        problems.append(where + ": a format specifier other than %s, or %%")
        return None
    arguments = ([strip_parens(argument) for argument in split_top(arguments_source, ",")]
                 if arguments_source.strip() else [])
    texts = template.split("%s")
    if len(texts) - 1 != len(arguments):
        problems.append(f"{where}: {len(texts) - 1} %s for {len(arguments)} arguments")
        return None
    pieces = []
    for text, argument in itertools.zip_longest(texts, arguments):
        pieces.append(("literal", text))
        if argument is not None:
            pieces.append(("expression", argument))
    return pieces


def concatenation_pieces(argument, problems, where):
    """A concatenation a + b + c as the sequence of its operands."""
    tokens = split_top(argument, "+")
    if len(tokens) >= 2 and not is_literal(tokens[0]) and not is_literal(tokens[1]):
        problems.append(where + ": the first two operands are expressions (numeric +?): "
                        + " + ".join(tokens[:2]))
    return [("literal", literal_body(token)) if is_literal(token)
            else ("expression", strip_parens(token)) for token in tokens]


def merged(pieces):
    """Adjacent literals merged, empty ones dropped, whitespace removed from expressions."""
    result = []
    for kind, text in pieces:
        if kind == "expression":
            text = squeezed(text)
        elif text == "":
            continue
        if result and kind == "literal" and result[-1][0] == "literal":
            result[-1] = ("literal", result[-1][1] + text)
        else:
            result.append((kind, text))
    return result


def message_pieces(argument, problems, where):
    """The message argument of a site as a list of ('literal', text) and ('expression', text),
    or None after a problem."""
    argument = argument.strip()
    match = re.fullmatch(r"(.*)\.formatted\((.*)\)", argument, re.S)
    if match and (is_literal(match.group(1).strip()) or match.group(1).strip().startswith("(")):
        pieces = template_pieces(match.group(1).strip(), match.group(2), problems, where)
    else:
        pieces = concatenation_pieces(argument, problems, where)
    return None if pieces is None else merged(pieces)


def line_of(text, index):
    return text.count("\n", 0, index) + 1


def sites(text):
    result = []
    for match in SITE.finditer(text):
        close = matching_paren(text, match.end())
        end = statement_end(text, close)
        result.append(Site(line_of(text, match.start()), text[match.end():close],
                           squeezed(text[close:end]), match.start(), end))
    return result


def unread_templates(text, file_sites):
    """The statements outside a site that build a template, as (line, squeezed statement)."""
    result = []
    for match in TEMPLATE_CALL.finditer(text):
        if any(site.start <= match.start() < site.end for site in file_sites):
            continue
        start = max(text.rfind(char, 0, match.start()) for char in ";{}") + 1
        result.append((line_of(text, match.start()),
                       squeezed(text[start:statement_end(text, match.start())])))
    return result


def new_unread(old_texts, new_texts):
    """The places (file:line) of the unread templates of new_texts that old_texts do not have;
    both are dictionaries from file names to texts."""
    before = collections.Counter(statement for text in old_texts.values()
                                 for _, statement in unread_templates(text, sites(text)))
    places = []
    for name, text in sorted(new_texts.items()):
        for line, statement in unread_templates(text, sites(text)):
            if before[statement] > 0:
                before[statement] -= 1
            else:
                places.append(f"{name.rsplit('/', 1)[-1]}:{line}")
    return places


def compare_file(name, old_text, new_text, problems):
    """Compare the sites of one file, in order. Returns the numbers of sites unchanged and of
    sites rewritten and proven the same."""
    old_sites, new_sites = sites(old_text), sites(new_text)
    if len(old_sites) != len(new_sites):
        problems.append(f"{name}: {len(old_sites)} sites before, {len(new_sites)} after "
                        "(code moved between files? use --across)")
        return 0, 0
    unchanged = proven = 0
    for old, new in zip(old_sites, new_sites):
        where = f"{name}:{new.line}"
        if old.rest != new.rest:
            problems.append(f"{where}: the rest of the statement changed: "
                            f"{old.rest} -> {new.rest}")
        if squeezed(old.argument) == squeezed(new.argument):
            unchanged += 1
            continue
        before = message_pieces(old.argument, problems, where + " (before)")
        after = message_pieces(new.argument, problems, where)
        if before is None or after is None:
            continue
        if before != after:
            problems.append(f"{where}: not the same message:\n"
                            f"    before {before}\n    after  {after}")
        else:
            proven += 1
    return unchanged, proven


def git(checkout, *args):
    result = subprocess.run(["git", "-C", checkout, *args], capture_output=True, text=True,
                            encoding="utf-8")
    if result.returncode != 0:
        sys.exit("git " + " ".join(args) + ": " + result.stderr.strip())
    return result.stdout


def files_at_base(checkout, base, folder):
    names = git(checkout, "ls-tree", "-r", "--name-only", base, "--", folder).split()
    return {name: git(checkout, "show", base + ":" + name).replace("\r\n", "\n")
            for name in names if name.endswith(".java")}


def files_now(checkout, folder):
    names = git(checkout, "ls-files", "--cached", "--others", "--exclude-standard", "--",
                folder).split()
    result = {}
    for name in names:
        path = os.path.join(checkout, name)
        if name.endswith(".java") and os.path.exists(path):
            with open(path, encoding="utf-8") as file:
                result[name] = file.read().replace("\r\n", "\n")
    return result


def compare_by_file(old_files, new_files, problems, unread):
    unchanged = proven = 0
    for name in sorted(set(old_files) | set(new_files)):
        short = name.rsplit("/", 1)[-1]
        old_text, new_text = old_files.get(name), new_files.get(name)
        if old_text is None or new_text is None:
            count = len(sites(new_text if old_text is None else old_text))
            if count:
                state = "new since BASE" if old_text is None else "deleted since BASE"
                problems.append(f"{short}: {state}, with {count} sites (use --across)")
            continue
        file_unchanged, file_proven = compare_file(short, old_text, new_text, problems)
        unchanged += file_unchanged
        proven += file_proven
        unread += new_unread({name: old_text}, {name: new_text})
    return unchanged, proven


def site_multiset(files, problems):
    result = collections.Counter()
    for name, text in files.items():
        for site in sites(text):
            pieces = message_pieces(site.argument, problems, f"{name}:{site.line}")
            if pieces is not None:
                result[(tuple(pieces), site.rest)] += 1
    return result


def compare_across(old_files, new_files, problems, unread):
    """Compare the sites of all the files as a multiset. Returns the number of sites matched."""
    old_problems, new_problems = [], []
    before = site_multiset(old_files, old_problems)
    after = site_multiset(new_files, new_problems)
    problems += sorted(set(new_problems) - set(old_problems))
    for label, side in (("only before", before - after), ("only after", after - before)):
        for (pieces, rest), count in sorted(side.items()):
            problems.append(f"{label} (x{count}): {list(pieces)} {rest}")
    unread += new_unread(old_files, new_files)
    return sum((before & after).values())


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--base", default="HEAD", help="the revision before the change")
    parser.add_argument("--checkout", default=".", help="the working tree after the change")
    parser.add_argument("--across", metavar="FOLDER",
                        help="compare the sites of FOLDER as a multiset, whatever their file")
    args = parser.parse_args()
    folder = args.across.rstrip("/") if args.across else "src/main/java"
    old_files = files_at_base(args.checkout, args.base, folder)
    new_files = files_now(args.checkout, folder)
    problems, unread = [], []
    if args.across:
        matched = compare_across(old_files, new_files, problems, unread)
        summary = (f"{matched} sites the same in {len(old_files)} files before, "
                   f"{len(new_files)} after")
    else:
        unchanged, proven = compare_by_file(old_files, new_files, problems, unread)
        summary = f"{unchanged} sites unchanged, {proven} rewritten and proven the same"
    for problem in problems:
        print(problem)
    if unread:
        print(f"{len(unread)} new or changed templates outside a site, not read (check by hand): "
              + ", ".join(unread))
    print(f"{summary}, {len(problems)} problems")
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
