package com.acme.harness.retrieval;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 代码脱敏：送给嵌入模型/LLM 前，掩码密钥、口令、令牌（对齐有赞"送模型前脱敏"红线）。
 * 宁可多掩，不可漏敏。
 */
public class Redactor {

    private record Rule(Pattern pattern, String replacement) {}

    private static final String MASK = "***REDACTED***";

    private static final List<Rule> RULES = List.of(
        new Rule(Pattern.compile("sk-[A-Za-z0-9_-]{8,}"), MASK),                 // Anthropic/OpenAI 风格 key
        new Rule(Pattern.compile("AKIA[0-9A-Z]{16}"), MASK),                     // AWS Access Key
        new Rule(Pattern.compile("(?i)(bearer)(\\s+)[A-Za-z0-9._\\-]{8,}"), "$1$2" + MASK),
        new Rule(Pattern.compile(                                               // 赋值型：password/secret/token/api_key = xxx
            "(?i)(password|passwd|secret|token|api[_-]?key)(\\s*[:=]\\s*)[\"']?[^\"'\\s,;)]+"),
            "$1$2" + MASK)
    );

    public record Redacted(String text, int count) {}

    public Redacted redact(String input) {
        if (input == null || input.isEmpty()) return new Redacted(input, 0);
        String out = input;
        int count = 0;
        for (Rule r : RULES) {
            Matcher m = r.pattern().matcher(out);
            int c = 0;
            while (m.find()) c++;
            if (c > 0) {
                count += c;
                out = r.pattern().matcher(out).replaceAll(r.replacement());
            }
        }
        return new Redacted(out, count);
    }
}
