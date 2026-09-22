package io.github.tools.openapi;

/** Path joining and template normalisation shared by the scanners. */
final class PathSupport {

    private PathSupport() {
    }

    /**
     * Joins path segments with single slashes and converts framework templates to OpenAPI ones:
     * {@code {id:\d+}} (JAX-RS and Spring regex variables) and {@code {*rest}} (Spring catch-all)
     * become {@code {id}} and {@code {rest}}. An empty result is {@code /}.
     */
    static String combine(String... segments) {
        StringBuilder sb = new StringBuilder();
        for (String segment : segments) {
            if (segment == null) {
                continue;
            }
            String s = stripTemplateRegex(segment.trim());
            int start = 0;
            int end = s.length();
            while (start < end && s.charAt(start) == '/') {
                start++;
            }
            while (end > start && s.charAt(end - 1) == '/') {
                end--;
            }
            if (start < end) {
                sb.append('/').append(s, start, end);
            }
        }
        String result = sb.toString().replaceAll("/{2,}", "/");
        return result.isEmpty() ? "/" : result;
    }

    static String stripTemplateRegex(String path) {
        StringBuilder out = new StringBuilder(path.length());
        int i = 0;
        while (i < path.length()) {
            char c = path.charAt(i);
            if (c != '{') {
                out.append(c);
                i++;
                continue;
            }
            int depth = 1;
            int j = i + 1;
            boolean inName = true;
            StringBuilder name = new StringBuilder();
            while (j < path.length()) {
                char d = path.charAt(j);
                if (d == '{') {
                    depth++;
                } else if (d == '}' && --depth == 0) {
                    break;
                }
                if (inName) {
                    if (d == ':') {
                        inName = false;
                    } else {
                        name.append(d);
                    }
                }
                j++;
            }
            String variable = name.toString().trim();
            if (variable.startsWith("*")) {
                variable = variable.substring(1);
            }
            out.append('{').append(variable).append('}');
            i = j + 1;
        }
        return out.toString();
    }
}
