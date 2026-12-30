package com.builder.htmlapp.tts;

import java.nio.file.*;
import java.util.*;

/** Symbol table + ids from a tiny-voca model.json (no JSON library: the array is flat). */
public final class TinyVocaSymbols {
    private final List<String> symbols = new ArrayList<>();
    private final Map<String, Integer> index = new HashMap<>();

    public TinyVocaSymbols(String modelJson) {
        String s = modelJson;
        int k = s.indexOf("\"symbols\"");
        if (k < 0) throw new IllegalArgumentException("no symbols");
        int open = s.indexOf('[', k), close = s.indexOf(']', open);
        String body = s.substring(open + 1, close);
        StringBuilder cur = null;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '"') {
                if (cur == null) { cur = new StringBuilder(); continue; }
                symbols.add(cur.toString()); index.putIfAbsent(cur.toString(), symbols.size() - 1); cur = null;
            } else if (cur != null) {
                if (c == '\\') {
                    char e = body.charAt(++i);
                    if (e == 'u') { cur.append((char) Integer.parseInt(body.substring(i + 1, i + 5), 16)); i += 4; }
                    else cur.append(e == 'n' ? '\n' : e == 't' ? '\t' : e);
                } else cur.append(c);
            }
        }
    }

    public int size() { return symbols.size(); }
    public List<String> all() { return java.util.Collections.unmodifiableList(symbols); }
    public int id(String symbol) { Integer i = index.get(symbol); return i != null ? i : index.getOrDefault("<unk>", 1); }
    public int[] ids(List<String> phones) {
        int[] out = new int[phones.size()];
        for (int i = 0; i < out.length; i++) out[i] = id(phones.get(i));
        return out;
    }

    public static void main(String[] a) throws Exception {
        TinyVocaSymbols t = new TinyVocaSymbols(new String(Files.readAllBytes(Paths.get(a[0])), java.nio.charset.StandardCharsets.UTF_8));
        System.out.println("symbols=" + t.size() + " bos=" + t.id("<bos>") + " pad=" + t.id("<pad>"));
        int ok = 0, bad = 0;
        for (String line : Files.readAllLines(Paths.get(a[1]))) {
            if (line.trim().isEmpty()) continue;
            int tab = line.lastIndexOf('\t');
            String sym = line.substring(0, tab);
            int want = Integer.parseInt(line.substring(tab + 1).trim());
            int got = t.id(sym);
            if (got == want) ok++; else { bad++; System.out.println("MISMATCH '" + sym + "' want=" + want + " got=" + got); }
        }
        System.out.println("ids: " + ok + "/" + (ok + bad) + " match");
    }
}
