package com.example.WebChat.Rag;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight in-memory retrieval: splits a source into chunks and ranks them against a query with BM25.
 * No external embedding service is needed, so retrieval is fast and deterministic.
 */
public final class Retriever {

    public record Chunk(int index, String text) {}

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "the", "and", "or", "but", "is", "are", "was", "were", "be", "been", "to", "of", "in",
            "on", "at", "for", "with", "by", "from", "as", "it", "this", "that", "these", "those", "you",
            "he", "she", "we", "they", "me", "my", "your", "our", "their", "what", "which", "who", "when",
            "where", "why", "how", "do", "does", "did", "about", "can", "could", "would", "should", "will",
            "there", "here", "so", "if", "then", "than", "any", "all", "some", "not", "no");

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private Retriever() {}

    /** Groups chat lines into windows of {@code windowSize} messages, overlapping by {@code overlap}. */
    public static List<Chunk> chunkMessages(List<String> lines, int windowSize, int overlap) {
        List<Chunk> chunks = new ArrayList<>();
        if (lines.isEmpty()) return chunks;
        int step = Math.max(1, windowSize - overlap);
        for (int start = 0; start < lines.size(); start += step) {
            int end = Math.min(lines.size(), start + windowSize);
            chunks.add(new Chunk(chunks.size(), String.join("\n", lines.subList(start, end))));
            if (end == lines.size()) break;
        }
        return chunks;
    }

    /** Splits a document into ~maxChars chunks on paragraph boundaries, with a small overlap for long paragraphs. */
    public static List<Chunk> chunkDocument(String doc, int maxChars, int overlap) {
        List<Chunk> chunks = new ArrayList<>();
        if (doc == null || doc.isBlank()) return chunks;
        StringBuilder current = new StringBuilder();
        for (String para : doc.split("\\n\\s*\\n")) {
            String p = para.strip();
            if (p.isEmpty()) continue;
            if (current.length() > 0 && current.length() + p.length() + 2 > maxChars) {
                chunks.add(new Chunk(chunks.size(), current.toString()));
                current.setLength(0);
            }
            if (p.length() > maxChars) {
                if (current.length() > 0) {
                    chunks.add(new Chunk(chunks.size(), current.toString()));
                    current.setLength(0);
                }
                int step = Math.max(1, maxChars - overlap);
                for (int i = 0; i < p.length(); i += step) {
                    chunks.add(new Chunk(chunks.size(), p.substring(i, Math.min(p.length(), i + maxChars))));
                    if (i + maxChars >= p.length()) break;
                }
            } else {
                if (current.length() > 0) current.append("\n\n");
                current.append(p);
            }
        }
        if (current.length() > 0) chunks.add(new Chunk(chunks.size(), current.toString()));
        return chunks;
    }

    /** Returns the top-k chunks with a positive BM25 score, best first. Empty if nothing matches the query. */
    public static List<Chunk> topK(List<Chunk> chunks, String query, int k) {
        List<String> queryTerms = tokenize(query);
        if (queryTerms.isEmpty() || chunks.isEmpty()) return List.of();

        List<Map<String, Integer>> termFreqs = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();
        Map<String, Integer> docFreq = new HashMap<>();
        double totalLen = 0;
        for (Chunk c : chunks) {
            Map<String, Integer> tf = new HashMap<>();
            List<String> tokens = tokenize(c.text());
            for (String t : tokens) tf.merge(t, 1, Integer::sum);
            for (String t : tf.keySet()) docFreq.merge(t, 1, Integer::sum);
            termFreqs.add(tf);
            lengths.add(tokens.size());
            totalLen += tokens.size();
        }
        double avgLen = Math.max(1, totalLen / chunks.size());
        int n = chunks.size();
        Set<String> uniqueTerms = new LinkedHashSet<>(queryTerms);

        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Map<String, Integer> tf = termFreqs.get(i);
            int len = lengths.get(i);
            double score = 0;
            for (String term : uniqueTerms) {
                int f = tf.getOrDefault(term, 0);
                if (f == 0) continue;
                int df = docFreq.getOrDefault(term, 0);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                score += idf * (f * (K1 + 1)) / (f + K1 * (1 - B + B * len / avgLen));
            }
            if (score > 0) scored.add(new double[]{i, score});
        }
        scored.sort((a, b) -> Double.compare(b[1], a[1]));
        List<Chunk> result = new ArrayList<>();
        for (int i = 0; i < Math.min(k, scored.size()); i++) {
            result.add(chunks.get((int) scored.get(i)[0]));
        }
        return result;
    }

    static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) return tokens;
        Matcher m = TOKEN.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String t = m.group();
            if (t.length() > 1 && !STOP_WORDS.contains(t)) tokens.add(t);
        }
        return tokens;
    }
}
