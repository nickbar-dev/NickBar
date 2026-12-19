package com.example.nickbar.desktop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Text catalogs are deliberately separate from music metadata and persisted IDs. */
final class DesktopStrings {
    private static final Map<String, Map<String, String>> CACHE = new ConcurrentHashMap<>();
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)\\}");
    private static final List<String> LANGUAGES = List.of("en", "es", "fr");

    private DesktopStrings() {}

    static String languageCode(String preference, Locale system) {
        String code = "system".equals(preference) ? system.getLanguage() : preference;
        return switch (code) {
            case "pt", "en", "es", "fr" -> code;
            default -> "en";
        };
    }

    static Locale locale(String code) {
        return switch (code) {
            case "pt" -> Locale.forLanguageTag("pt-BR");
            case "es" -> Locale.forLanguageTag("es-ES");
            case "fr" -> Locale.FRANCE;
            default -> Locale.US;
        };
    }

    private static Map<String, String> catalog(String code) {
        if ("pt".equals(code)) return Map.of();
        return CACHE.computeIfAbsent(code, c -> {
            Map<String, String> entries = new HashMap<>();
            try (InputStream input = DesktopStrings.class.getResourceAsStream("/i18n/" + c + ".tsv")) {
                if (input != null) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            int tab = line.indexOf('\t');
                            if (tab > 0) entries.put(line.substring(0, tab), line.substring(tab + 1));
                        }
                    }
                }
            } catch (IOException e) {
                System.err.println("NickBar language catalog: " + e.getMessage());
            }
            return Map.copyOf(entries);
        });
    }

    static String text(String code, String key, Object... args) {
        String translated = catalog(code).get(key);
        if (translated == null && !"pt".equals(code)) translated = catalog("en").get(key);
        if (translated == null) translated = key;
        final Matcher matcher = PLACEHOLDER.matcher(translated);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            int index = Integer.parseInt(matcher.group(1));
            String replacement = index < args.length ? String.valueOf(args[index]) : matcher.group();
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static final class MessageIndex {
        static final Map<String,String> REVERSE = reverse();
        static final List<StatusPattern> PATTERNS = patterns();

        private static Map<String,String> reverse() {
            Map<String,String> entries = new HashMap<>();
            for (String from : LANGUAGES)
                for (Map.Entry<String,String> e : catalog(from).entrySet())
                    if (!PLACEHOLDER.matcher(e.getValue()).find())
                        entries.putIfAbsent(e.getValue(), e.getKey());
            return Map.copyOf(entries);
        }

        private static List<StatusPattern> patterns() {
            List<StatusPattern> result = new ArrayList<>();
            for (String key : List.of("Serviço retornou HTTP {0}", "Não foi possível conectar (HTTP {0}).",
                    "{0} resultados", "Campo não suportado: {0}")) {
                result.add(StatusPattern.of(key,key));
                for (String lang : LANGUAGES) {
                    String value = catalog(lang).get(key);
                    if (value != null) result.add(StatusPattern.of(key,value));
                }
            }
            return List.copyOf(result);
        }
    }

    private record StatusPattern(String key, Pattern pattern, List<Integer> indices) {
        static StatusPattern of(String key,String template) {
            Matcher m=PLACEHOLDER.matcher(template);
            StringBuilder regex=new StringBuilder("^");
            List<Integer> indices=new ArrayList<>();
            int start=0;
            while(m.find()) {
                regex.append(Pattern.quote(template.substring(start,m.start()))).append("(.+?)");
                indices.add(Integer.parseInt(m.group(1)));
                start=m.end();
            }
            regex.append(Pattern.quote(template.substring(start))).append("$");
            return new StatusPattern(key,Pattern.compile(regex.toString()),List.copyOf(indices));
        }
    }

    // Only use for application status messages, never for song titles, user text or filenames.
    // It lets a status already on screen follow a new language without restarting work.
    static String message(String code, String value) {
        if (value.isEmpty()) return value;
        Map<String, String> english = catalog("en");
        if (english.containsKey(value)) return text(code, value);
        String key = MessageIndex.REVERSE.get(value);
        if (key != null) return text(code,key);
        for (StatusPattern p : MessageIndex.PATTERNS) {
            Matcher m=p.pattern.matcher(value);
            if (m.matches()) {
                Object[] args=new Object[p.indices.stream().mapToInt(Integer::intValue).max().orElse(-1)+1];
                for(int i=0;i<p.indices.size();i++)args[p.indices.get(i)]=m.group(i+1);
                return text(code,p.key,args);
            }
        }
        // A few status messages append a filename, error or timestamp after a prefix.
        for (String prefixKey : List.of("Exportado: ", "Última release: ", "Pausa programada às ",
                "Conexão IPC interrompida: ", "Biblioteca nativa IPC indisponível: ")) {
            if (value.startsWith(prefixKey)) return text(code, prefixKey) + value.substring(prefixKey.length());
            for (String from : LANGUAGES) {
                String prefix = catalog(from).get(prefixKey);
                if (prefix != null && value.startsWith(prefix)) return text(code, prefixKey) + value.substring(prefix.length());
            }
        }
        return value;
    }
}
