package com.acme.harness.retrieval;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * 代码库检索门面：grep 式关键词搜索 + 脱敏，产出可喂给方案/编码 Agent 的上下文。
 * 这是"工作区代码理解"层（文本搜索，无需嵌入模型）。
 * 向量 RAG（跨仓库依赖召回）需嵌入模型/key，另由 EmbeddingRetriever 接口承接（此处未做，留接缝）。
 */
@Component
public class CodeRetriever {

    private static final Set<String> EXTS = Set.of(
            "java", "py", "md", "sql", "xml", "yml", "yaml", "ts", "js", "go", "kt");
    private static final long MAX_FILE_BYTES = 1_000_000;

    private final Redactor redactor;

    public CodeRetriever(Redactor redactor) {
        this.redactor = redactor;
    }

    /** 在 repo 中按关键词（忽略大小写、子串匹配）检索命中行，脱敏后返回，至多 limit 条。 */
    public List<CodeSnippet> locate(Path repo, Collection<String> keywords, int limit) {
        List<CodeSnippet> out = new ArrayList<>();
        if (repo == null || !Files.isDirectory(repo) || keywords == null || keywords.isEmpty()) return out;
        List<String> kws = keywords.stream().map(String::toLowerCase).filter(k -> !k.isBlank()).toList();
        if (kws.isEmpty()) return out;

        try (Stream<Path> files = Files.walk(repo)) {
            for (Path f : (Iterable<Path>) files.filter(this::isSearchable)::iterator) {
                String rel = repo.relativize(f).toString();
                List<String> lines = Files.readAllLines(f);
                for (int i = 0; i < lines.size() && out.size() < limit; i++) {
                    String line = lines.get(i);
                    String low = line.toLowerCase();
                    if (kws.stream().anyMatch(low::contains)) {
                        String safe = redactor.redact(line.strip()).text();
                        out.add(new CodeSnippet(rel, i + 1, safe));
                    }
                }
                if (out.size() >= limit) break;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** 组装成可放进 prompt 的一段（已脱敏）；无命中返回空串。 */
    public String contextFor(Path repo, Collection<String> keywords, int limit) {
        List<CodeSnippet> snippets = locate(repo, keywords, limit);
        if (snippets.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (CodeSnippet s : snippets) sb.append(s).append('\n');
        return sb.toString();
    }

    private boolean isSearchable(Path p) {
        try {
            if (!Files.isRegularFile(p)) return false;
            String name = p.getFileName().toString();
            int dot = name.lastIndexOf('.');
            if (dot < 0 || !EXTS.contains(name.substring(dot + 1).toLowerCase())) return false;
            return Files.size(p) <= MAX_FILE_BYTES;
        } catch (IOException e) {
            return false;
        }
    }
}
