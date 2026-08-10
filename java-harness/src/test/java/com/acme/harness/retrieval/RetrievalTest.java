package com.acme.harness.retrieval;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 代码库检索三件套（脱敏 / 符号索引 / grep 检索）——纯确定性，无需 key/网络。 */
class RetrievalTest {

    // ── 脱敏 ──
    @Test void redactorMasksSecretsKeepsCode() {
        var r = new Redactor().redact("""
                String key = "sk-ant-ABCD1234EFGH";
                password=hunter2secret
                int x = 5;
                Authorization: Bearer abcdef123456xyz
                """);
        assertFalse(r.text().contains("sk-ant-ABCD1234EFGH"));
        assertFalse(r.text().contains("hunter2secret"));
        assertFalse(r.text().contains("abcdef123456xyz"));
        assertTrue(r.text().contains("int x = 5;"));           // 正常代码保留
        assertEquals(3, r.count());
    }

    // ── 符号索引（AST-lite）──
    @Test void symbolIndexFindsTypes(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("Foo.java"),
                "package a;\npublic class Foo {\n  public int bar(int x){return x;}\n}\n");
        Files.writeString(dir.resolve("Baz.java"), "interface Baz {}\n");
        var idx = new SymbolIndex();
        var all = idx.build(dir);

        assertFalse(idx.find(all, "Foo").isEmpty());
        assertEquals("class", idx.find(all, "Foo").get(0).kind());
        assertFalse(idx.find(all, "Baz").isEmpty());
        assertFalse(idx.find(all, "bar").isEmpty());           // 方法也被索引
    }

    // ── grep 检索 + 脱敏 ──
    @Test void retrieverLocatesAndRedacts(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("OrderExportService.java"),
                "class OrderExportService {\n  String apiKey = \"sk-test12345678\";\n  void export(){}\n}\n");
        Files.writeString(dir.resolve("Unrelated.java"), "class Unrelated {}\n");
        var retriever = new CodeRetriever(new Redactor());

        var hits = retriever.locate(dir, List.of("export"), 20);
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().anyMatch(s -> s.path().equals("OrderExportService.java")));
        // 命中行里的密钥被脱敏
        assertTrue(hits.stream().noneMatch(s -> s.text().contains("sk-test12345678")));
    }

    @Test void retrieverEmptyWhenNoMatchOrNoRepo(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("A.java"), "class A {}\n");
        var retriever = new CodeRetriever(new Redactor());
        assertTrue(retriever.locate(dir, List.of("nonexistentxyz"), 20).isEmpty());
        assertTrue(retriever.locate(null, List.of("x"), 20).isEmpty());
        assertEquals("", retriever.contextFor(dir, List.of("nonexistentxyz"), 20));
    }
}
