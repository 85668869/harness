package com.acme.harness.eval;

/** 评测结论：是否达标 + 分数(0-1) + 理由。 */
public record Verdict(boolean passed, double score, String reason) {}
