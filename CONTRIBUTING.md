# 贡献指南

本指南面向所有希望为 `java-harness` 项目贡献代码的开发者。请遵循以下规范，以确保协作顺畅、代码质量稳定。

## 1. 本地构建与运行

1. 进入项目目录：`cd java-harness`
2. 构建 Docker 镜像：`docker build -t java-harness .`
3. 运行容器（端口映射请按实际 `Dockerfile` 调整）：`docker run -p 8080:8080 java-harness`

## 2. 分支命名规范

- **功能开发**：`feature/<简述>`，例如 `feature/add-login-api`
- **缺陷修复**：`fix/<简述>`，例如 `fix/null-pointer-exception`

## 3. 提交信息规范

提交信息使用简化版 Conventional Commits 格式：

```
类型: 简述
```

常用类型：

- `feat:` 新增功能
- `fix:` 修复缺陷
- `docs:` 文档变更
- `refactor:` 重构
- `test:` 测试相关

示例：

```
feat: 新增登录接口
fix: 修复空指针异常
```

## 4. 提 PR 基本流程

1. 拉取最新 `main` 分支：`git pull origin main`
2. 新建分支（遵循上述命名规范）：`git checkout -b feature/xxx`
3. 提交修改：`git commit -m "feat: 简述"`
4. 推送分支：`git push origin feature/xxx`
5. 创建 PR 并引用关联的 Issue（如有）
