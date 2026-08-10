#!/usr/bin/env bash
# 脚手架：新建一个需求目录，从模板初始化 spec / state / 子目录
# 用法：./.harness/scripts/new-requirement.sh <编号> <需求名>
#   例：./.harness/scripts/new-requirement.sh 001 用户批量导出
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TPL="$ROOT/.harness/templates"

if [ $# -lt 2 ]; then
  echo "用法: $0 <编号> <需求名>   例: $0 001 用户批量导出"; exit 1
fi
ID="$1"; NAME="$2"
DIR="$ROOT/requirements/${ID}-${NAME}"

if [ -d "$DIR" ]; then echo "已存在: $DIR"; exit 1; fi
mkdir -p "$DIR/contracts" "$DIR/stories"

TODAY="$(date +%Y-%m-%d)"
# spec.md：从模板复制并回填占位符
sed -e "s/{{需求名}}/${NAME}/g" -e "s/{{###}}/${ID}/g" -e "s/{{日期}}/${TODAY}/g" \
    "$TPL/spec-template.md" > "$DIR/spec.md"
# state.yaml：初始化状态机
sed -e "s/{{需求名}}/${NAME}/g" -e "s/{{###}}/${ID}/g" -e "s/{{日期}}/${TODAY}/g" \
    "$TPL/state-template.yaml" > "$DIR/state.yaml"
# 其余模板留待各阶段生成
cp "$TPL/tasks-template.md" "$DIR/tasks.md"

echo "✅ 已创建需求目录: $DIR"
echo "   下一步: 编码 Agent 前先过 clarify 门禁(见 .harness/templates/clarify-checklist.md)，冻结 spec.md"
