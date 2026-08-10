package com.acme.harness.retrieval;

/** 一段检索命中的代码：相对路径 + 行号 + （已脱敏的）文本。 */
public record CodeSnippet(String path, int line, String text) {
    @Override public String toString() {
        return "[" + path + ":" + line + "] " + text;
    }
}
