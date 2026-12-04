package com.finsight.assistant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Markdown-section-aware typology loader.
 *
 * <p>Unlike naive paragraph splitting (which dropped concise rules &lt; 80 chars and
 * orphaned headings from their bullet lists), this loader tracks the active Markdown
 * heading hierarchy ({@code #}, {@code ##}, {@code ###}), groups short paragraphs and
 * bullets together with their section context up to {@link #MAX_CHUNK_CHARS}, and
 * splits oversized sections with {@link #CHUNK_OVERLAP_CHARS} overlap.
 */
@Component
public class TypologyLoader {

    private static final Logger log = LoggerFactory.getLogger(TypologyLoader.class);

    static final int MAX_CHUNK_CHARS = 900;
    static final int CHUNK_OVERLAP_CHARS = 120;

    private final ResourcePatternResolver resourceResolver;

    public TypologyLoader(ResourcePatternResolver resourceResolver) {
        this.resourceResolver = resourceResolver;
    }

    public List<String[]> loadDocumentChunks() throws IOException {
        Resource[] resources = resourceResolver.getResources("classpath:typologies/*.md");
        log.info("Found {} typology documents on classpath", resources.length);

        List<String[]> chunks = new ArrayList<>();

        for (Resource resource : resources) {
            String filename = resource.getFilename();
            String fullText = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            List<String> docChunks = chunkMarkdown(filename, fullText);
            for (String chunkText : docChunks) {
                chunks.add(new String[]{filename, chunkText});
            }
            log.debug("Loaded {} section-aware chunks from {}", docChunks.size(), filename);
        }

        log.info("Total typology chunks loaded for embedding: {}", chunks.size());
        return chunks;
    }

    static List<String> chunkMarkdown(String filename, String fullText) {
        if (fullText == null || fullText.isBlank()) {
            return List.of();
        }

        String h1 = "", h2 = "", h3 = "";
        List<String> result = new ArrayList<>();
        StringBuilder currentSectionBody = new StringBuilder();
        String currentBreadcrumb = filename != null ? filename : "typology";

        String[] lines = fullText.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.equals("---") || line.equals("***")) {
                continue;
            }
            if (line.startsWith("# ")) {
                flushSection(currentBreadcrumb, currentSectionBody, result);
                h1 = line.substring(2).trim();
                h2 = "";
                h3 = "";
                currentBreadcrumb = formatBreadcrumb(filename, h1, h2, h3);
            } else if (line.startsWith("## ")) {
                flushSection(currentBreadcrumb, currentSectionBody, result);
                h2 = line.substring(3).trim();
                h3 = "";
                currentBreadcrumb = formatBreadcrumb(filename, h1, h2, h3);
            } else if (line.startsWith("### ")) {
                flushSection(currentBreadcrumb, currentSectionBody, result);
                h3 = line.substring(4).trim();
                currentBreadcrumb = formatBreadcrumb(filename, h1, h2, h3);
            } else if (!line.isEmpty()) {
                if (currentSectionBody.length() > 0) {
                    currentSectionBody.append("\n");
                }
                currentSectionBody.append(line);
            } else if (currentSectionBody.length() >= MAX_CHUNK_CHARS) {
                flushSection(currentBreadcrumb, currentSectionBody, result);
            }
        }
        flushSection(currentBreadcrumb, currentSectionBody, result);
        return result;
    }

    private static void flushSection(String breadcrumb, StringBuilder body, List<String> out) {
        String text = body.toString().trim();
        body.setLength(0);
        if (text.isEmpty()) {
            return;
        }
        String prefix = "[" + breadcrumb + "]\n";
        if (prefix.length() + text.length() <= MAX_CHUNK_CHARS) {
            out.add(prefix + text);
            return;
        }

        int step = Math.max(100, MAX_CHUNK_CHARS - prefix.length() - CHUNK_OVERLAP_CHARS);
        int maxBody = Math.max(150, MAX_CHUNK_CHARS - prefix.length());
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + maxBody);
            out.add(prefix + text.substring(start, end).trim());
            if (end >= text.length()) {
                break;
            }
            start += step;
        }
    }

    private static String formatBreadcrumb(String filename, String h1, String h2, String h3) {
        List<String> parts = new ArrayList<>();
        if (filename != null && !filename.isBlank()) parts.add(filename);
        if (!h1.isBlank()) parts.add(h1);
        if (!h2.isBlank()) parts.add(h2);
        if (!h3.isBlank()) parts.add(h3);
        return String.join(" > ", parts);
    }
}
