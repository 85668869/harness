#!/usr/bin/env bash
# 前置依赖自动完成（机器静默执行，对应 Orchestration 支柱）
# "用户不应该为流程本身花一秒钟" —— 埋点/依赖/版本检查全自动，不打扰用户。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
echo "== preflight: $(date +%FT%T) =="

# 1) 校验脚手架完整性
for f in ".harness/constitution.md" ".harness/templates/spec-template.md" \
         ".harness/templates/story-template.md" ".harness/agents"; do
  if [ -e "$ROOT/$f" ]; then echo "  [ok] $f"; else echo "  [缺失] $f"; fi
done

# 2) MCP / 工具依赖检查（占位：接你实际的 MCP 健康检查）
echo "  [todo] MCP 依赖健康检查（代码库检索 / 知识库 / 沙箱 / 评测器）"

# 3) 版本检查（占位：比对本地与 Skill 市场版本）
echo "  [todo] Skill 版本比对与自动更新"

# 4) 埋点（占位：记录一次启动）
echo "  [todo] 启动埋点记录"

echo "== preflight done =="
