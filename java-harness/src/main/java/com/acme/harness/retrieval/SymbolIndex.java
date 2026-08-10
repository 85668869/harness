package com.acme.harness.retrieval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * AST-lite 符号索引：正则扫描（非完整解析）提取类型/方法声明。
 * 对应"目标仓库定位/工作区理解"里的结构层——轻量、无依赖、够用即可。
 */
public class SymbolIndex {

    public record Symbol(String kind, String name, String path, int line) {}

    private static final Pattern TYPE =
        Pattern.compile("\\b(class|interface|record|enum)\\s+([A-Za-z_][A-Za-z0-9_]*)");
    private static final Pattern METHOD =
        Pattern.compile("^\\s*(?:public|protected|private)\\s+(?:static\\s+)?[\\w<>\\[\\],?\\s]+\\s+([a-zA-Z_]\\w*)\\s*\\(");

    /** 扫描目录下所有 .java，抽取类型与方法声明。 */
    public List<Symbol> build(Path repo) throws IOException {
        List<Symbol> out = new ArrayList<>();
        if (repo == null || !Files.isDirectory(repo)) return out;
        try (Stream<Path> files = Files.walk(repo)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                List<String> lines = Files.readAllLines(f);
                String rel = repo.relativize(f).toString();
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    Matcher t = TYPE.matcher(line);
                    if (t.find()) out.add(new Symbol(t.group(1), t.group(2), rel, i + 1));
                    Matcher m = METHOD.matcher(line);
                    if (m.find()) out.add(new Symbol("method", m.group(1), rel, i + 1));
                }
            }
        }
        return out;
    }

    /** 按名字（忽略大小写）查符号定义位置。 */
    public List<Symbol> find(List<Symbol> all, String name) {
        List<Symbol> hits = new ArrayList<>();
        for (Symbol s : all) if (s.name().equalsIgnoreCase(name)) hits.add(s);
        return hits;
    }
}
