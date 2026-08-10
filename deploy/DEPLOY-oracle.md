# 部署到 Oracle Cloud 永久免费（Docker + 直连 8080）

后端：Java Spring Boot（`java-harness`，不改技术栈）。运行方式：Docker 容器；对外：直连 8080 HTTP。
镜像多阶段构建（`java-harness/Dockerfile`），jar 内含前端 `app.html`（同源），一个容器同时提供页面与 `/api`。

> 我（助手）无法登录你的 Oracle 账号，也无法 SSH 到你的机器。以下命令由你在自己环境执行。

## 1. 创建 Always Free 实例
- OCI 控制台 → Compute → Instances → Create。
- Shape：**Ampere A1 Flex（Always Free 合格）**，如 1 OCPU / 6GB 即可；镜像 **Ubuntu 22.04**。
- 下载/保存 SSH 私钥；记下**公网 IP**。

## 2. 放行 8080（两处都要）
**(a) VCN 安全列表**：Networking → VCN → Subnet → Security List → Add Ingress Rule
- Source `0.0.0.0/0`（或只填你的公网 IP，更安全）、IP Protocol `TCP`、Destination Port `8080`。

**(b) 实例内防火墙**（Ubuntu on OCI 默认有 iptables）：
```bash
sudo iptables -I INPUT 6 -m state --state NEW -p tcp --dport 8080 -j ACCEPT
sudo netfilter-persistent save
```

## 3. SSH 登录 + 装 Docker
```bash
ssh -i /path/to/key ubuntu@<公网IP>
sudo apt-get update && sudo apt-get install -y docker.io
sudo systemctl enable --now docker
sudo usermod -aG docker ubuntu && exit    # 重新登录使 docker 免 sudo
```

## 4. 上传后端源码（无 Git 时用 scp）
在**本机**执行（把整个 java-harness 传上去）：
```bash
scp -i /path/to/key -r "产研能效系统/java-harness" ubuntu@<公网IP>:~/java-harness
```
（若已推到 GitHub，则 VM 上 `git clone` 亦可。）

## 5. 配置 DeepSeek key（服务器上，勿进仓库）
```bash
# 在 VM 上：
cat > ~/harness.env <<'EOF'
LLM_PROVIDER=deepseek
LLM_API_KEY=sk-换成你新建的key
LLM_BASE_URL=https://api.deepseek.com
LLM_MODEL=deepseek-chat
API_TOKEN=换成一串你自己的随机令牌
EOF
chmod 600 ~/harness.env
```

## 6. 构建并运行容器
```bash
cd ~/java-harness
docker build -t harness .            # 多阶段：Maven 从 Maven Central 拉依赖并打 jar（首次几分钟）
docker run -d --name harness --restart unless-stopped \
  --env-file ~/harness.env -v harness-data:/app/data -p 8080:8080 harness
```

### 6b.（可选）小内存机器 / 不想在服务器上编译
上面第 6 步会在服务器上跑 Maven 编译（峰值约 400–700MB 内存）。若机器只有 1C1G，或不想让服务器参与编译，改用**运行时专用镜像**：本地打好 jar，服务器只拷 jar + 起 JRE（构建几乎不吃资源）。两种镜像最终体积一样，差别只在「谁来编译」。
```bash
# ① 本地（Mac，需 JDK21+Maven）：打 jar 并命名为 app.jar
cd 产研能效系统/java-harness
mvn -q -DskipTests package && cp target/java-harness-0.1.0-SNAPSHOT.jar app.jar

# ② 上传 jar 和运行时 Dockerfile 到服务器
scp app.jar Dockerfile.runtime ubuntu@<公网IP>:~/java-harness/

# ③ 服务器：只拷 jar 构建（秒级），再运行
cd ~/java-harness
docker build -f Dockerfile.runtime -t harness .
docker run -d --name harness --restart unless-stopped --env-file ~/harness.env -v harness-data:/app/data -p 8080:8080 harness
```
> 本机已实测：`Dockerfile.runtime` 构建秒级、`/api/health` 通、带令牌真生成方案，与多阶段镜像行为一致。

## 7. 验证
```bash
curl -s http://localhost:8080/api/health          # {"ok":true,"llm":"OpenAiCompatLlmClient",...}
```
浏览器打开：`http://<公网IP>:8080/app.html` → 点「生成技术方案」→ DeepSeek 真产出。

## 8. 运维
```bash
docker logs -f harness         # 看日志
# 更新代码后：
cd ~/java-harness && git pull   # 或重新 scp
docker build -t harness . && docker rm -f harness && \
docker run -d --name harness --restart unless-stopped --env-file ~/harness.env -p 8080:8080 harness
```

## ⚠️ 安全提醒
- **8080 是明文 HTTP**。`/api/*` 已内置**访问令牌**：`harness.env` 设 `API_TOKEN` 后，除 `/api/health` 外都需请求头 `X-Api-Token` 匹配，否则 401（前端首次会提示输入并记住）。**务必设 `API_TOKEN`**，否则公网任何人可调 `/api/design` 烧额度。想再收紧可把安全列表 Ingress 的 Source 限成你的 IP。
- 本机已用 Docker 实测：镜像可构建、容器内 Java 21 启动、`/api/health` 通；无令牌调 `/api/design` 返回 401，带正确 `X-Api-Token` 返回 DeepSeek 真方案。
- key 只放 `~/harness.env`（chmod 600）与容器环境变量，**不进镜像、不进仓库**。先把之前泄露的 key 轮换，再用新 key。
- **P3 起运行镜像为 JDK**：编码阶段会在容器内编译并运行 LLM 生成的代码。已做**安全隔离沙箱**（清子进程环境→读不到 key、降权非 root sandbox 用户、独立 `/sandbox` 目录跑完即清、数据卷 `0700` 不可穿越、ulimit+`-Xmx`+timeout 资源上限）。**残留**：未阻断网络出站——公网更严可用 `docker run --network=none` 的独立执行容器，或给主容器 `--cap-add` 后启用网络命名空间隔离。需求数据与评测集 `evalset.jsonl` 在数据卷 `harness-data` 里。
- 需要 HTTPS/域名时，再在前面加 nginx + Let's Encrypt（本方案未含）。
