package jKendrick;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every place of the code that raises an error or a warning is reached by a case of {@link
 * GoldenMessagesTest}, or is listed with the reason.
 *
 * <p>A site is a {@code new SemanticException(}, {@code new KendrickSyntaxException(}, {@code new
 * IllegalArgumentException(}, {@code new IllegalStateException(} or {@code warnings.add(} in {@code
 * src/main/java}, with its statement up to the next semicolon outside string literals. Its keys are
 * the fragments of three characters or more of the statement's string literals, split at format
 * specifiers. A site is covered when every key appears in a {@code .messages} file.
 *
 * <p>A site that is not covered must be listed in a {@code .unreachable} file (no script reaches
 * it) or in a {@code .unchecked} file (its message is built from a variable, so it has no keys; the
 * reason names the cases that show it). A line of these files is {@code File.java "fragment"
 * reason}, where the fragment is a piece of the site's statement; it lists the sites of the file
 * whose statement contains the fragment, which must be one site, or {@code n} sites when the
 * fragment is followed by {@code xn} (as in {@code "operator " x2}). Lines starting with {@code #}
 * are comments. A line that lists another number of sites fails the test, so that the lists cannot
 * go stale and a new site with the same text is not listed without notice.
 *
 * <p>Known weakness: a site whose literals all appear in the message of another site (two sites
 * with the same text) counts as covered when only the other is reached.
 */
class GoldenMessagesCoverageTest {

    private static final Pattern SITE =
            Pattern.compile(
                    "new (SemanticException|KendrickSyntaxException|IllegalArgumentException"
                            + "|IllegalStateException)\\(|warnings\\.add\\(");
    private static final Pattern LITERAL = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern FORMAT_SPECIFIER = Pattern.compile("%[-0-9.]*[sdfg]|%n");
    private static final Pattern EXEMPTION =
            Pattern.compile("(\\S+\\.java) \"([^\"]+)\" (?:x(\\d+) )?(.+)");
    private static final Path MAIN =
            Paths.get(System.getProperty("basedir", "."), "src", "main", "java");

    /** A site: its file, its line (for the report only) and its statement. */
    private record Site(String file, int line, String statement) {
        @Override
        public String toString() {
            return file + ":" + line;
        }
    }

    /**
     * Listed sites: the file, the fragment of their statements, how many sites it lists, and where
     * the line is.
     */
    private record Exemption(String file, String fragment, int count, String source) {
        boolean lists(Site site) {
            return site.file.equals(file) && site.statement.contains(fragment);
        }
    }

    @Test
    void everySiteIsReachedOrListed() throws IOException {
        String messages = contents(".messages");
        List<Exemption> exemptions = new ArrayList<>();
        exemptions.addAll(exemptions(".unreachable"));
        exemptions.addAll(exemptions(".unchecked"));
        List<Site> sites = sites();
        List<String> problems = new ArrayList<>();
        for (Site site : sites) {
            if (exemptions.stream().anyMatch(exemption -> exemption.lists(site))) {
                continue;
            }
            List<String> keys = keys(site.statement);
            if (keys.isEmpty()) {
                problems.add(site + ": a message built from a variable, not in a .unchecked file");
                continue;
            }
            List<String> absent = new ArrayList<>();
            for (String key : keys) {
                if (!messages.contains(key)) {
                    absent.add(key);
                }
            }
            if (!absent.isEmpty()) {
                problems.add(site + ": no case gives " + absent);
            }
        }
        for (Exemption exemption : exemptions) {
            long listed = sites.stream().filter(exemption::lists).count();
            if (listed != exemption.count) {
                problems.add(
                        exemption.source
                                + ": "
                                + exemption.file
                                + " \""
                                + exemption.fragment
                                + "\" lists "
                                + listed
                                + " sites, not "
                                + exemption.count);
            }
        }
        assertTrue(sites.size() > 50, "too few sites found in " + MAIN + ": " + sites.size());
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /** The sites of src/main/java, in file order. */
    private static List<Site> sites() throws IOException {
        List<Site> sites = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(MAIN)) {
            files = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        }
        for (Path path : files) {
            String text = Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n");
            Matcher matcher = SITE.matcher(text);
            while (matcher.find()) {
                sites.add(
                        new Site(
                                path.getFileName().toString(),
                                lineOf(text, matcher.start()),
                                statement(text, matcher.start())));
            }
        }
        return sites;
    }

    private static int lineOf(String text, int offset) {
        return (int) text.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
    }

    /** The text from a site to the next semicolon outside string literals. */
    private static String statement(String text, int start) {
        int i = start;
        while (i < text.length() && text.charAt(i) != ';') {
            if (text.charAt(i) == '"') {
                Matcher literal = LITERAL.matcher(text);
                i = literal.find(i) && literal.start() == i ? literal.end() : i + 1;
            } else {
                i++;
            }
        }
        return text.substring(start, i);
    }

    /** The fragments of three characters or more of a statement's string literals. */
    private static List<String> keys(String statement) {
        List<String> keys = new ArrayList<>();
        Matcher literal = LITERAL.matcher(statement);
        while (literal.find()) {
            for (String part : FORMAT_SPECIFIER.split(unescaped(literal.group(1)))) {
                if (part.strip().length() >= 3) {
                    keys.add(part.strip());
                }
            }
        }
        return keys;
    }

    private static String unescaped(String literal) {
        return literal.replace("\\n", "\n")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\'", "'")
                .replace("\\\\", "\\");
    }

    /** The concatenated contents of the files of the golden directory with this extension. */
    private static String contents(String extension) throws IOException {
        StringBuilder text = new StringBuilder();
        for (Path path : files(extension)) {
            text.append(Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n"));
        }
        return text.toString();
    }

    private static List<Exemption> exemptions(String extension) throws IOException {
        List<Exemption> exemptions = new ArrayList<>();
        for (Path path : files(extension)) {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).strip();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String source = path.getFileName() + ":" + (i + 1);
                Matcher matcher = EXEMPTION.matcher(line);
                if (!matcher.matches()) {
                    throw new AssertionError(source + ": expected File.java \"fragment\" reason");
                }
                int count = matcher.group(3) == null ? 1 : Integer.parseInt(matcher.group(3));
                exemptions.add(new Exemption(matcher.group(1), matcher.group(2), count, source));
            }
        }
        return exemptions;
    }

    private static List<Path> files(String extension) throws IOException {
        try (Stream<Path> list = Files.list(GoldenMessagesTest.REFERENCES)) {
            return list.filter(path -> path.toString().endsWith(extension)).sorted().toList();
        }
    }
}
