# 部署到 Google Cloud Run + Neon

单容器部署：前端打包产物由 Spring Boot 在根路径托管，接口位于 `/api`，数据库使用 Neon 免费版。
本地开发不受影响：不设置 `APP_ACCESS_PASSWORD` 时不启用登录保护，`start.ps1` 照常使用。

```
浏览器 ──HTTPS──> Cloud Run（us-east4，单实例）──JDBC/SSL──> Neon（aws-us-east-1）
                         │
                         └──HTTPS──> Gemini API
浏览器 ──wss（临时 token）──> Gemini Live（语音转写）
```

## 费用说明

| 资源 | 免费额度 | 本方案用量 |
| --- | --- | --- |
| Cloud Run（按请求计费） | 每月 180,000 vCPU 秒、360,000 GiB 秒、200 万请求 | 个人使用远低于额度 |
| Artifact Registry | 0.5 GiB 存储 | 清理策略只保留最近 2 个镜像 |
| Secret Manager | 6 个有效版本、每月 1 万次访问 | 4 个密钥 |
| Neon Free | 每项目每月 100 CU 小时、1 GB 存储 | 空闲 5 分钟自动挂起 |

注意：

- 300 美元试用赠金**不能**支付 AI Studio 的 Gemini API 费用，AI 调用仍走 Gemini API 自己的免费档或付费档。
- 预算提醒只发通知，不会停止服务；真正的费用上限是 `--max-instances=1`。
- 试用 90 天到期前必须升级为付费账号，否则账号关闭，30 天后资源被删除。升级后剩余赠金仍可使用。
- 在中国大陆访问 `*.run.app` 和 Gemini 语音地址需要代理。

以下命令均在仓库根目录的 PowerShell 中执行。

## 1. 创建 Neon 数据库

1. 在 Neon 控制台新建项目，区域选 **AWS US East (N. Virginia)**。Postgres 版本可以用 Neon 的默认值（目前是 18）：本地 16 的数据可以直接导入更高版本。
2. 点项目首页的 **Connect**，关闭 **Connection pooling**，复制直连地址（主机名不含 `-pooler`），形如：

   ```
   postgresql://neondb_owner:<密码>@ep-xxx.us-east-1.aws.neon.tech/neondb?sslmode=require&channel_binding=require
   ```

3. 用记事本把地址保存到仓库根目录的 `.env.neon`（单行，已被 git 忽略），避免密码留在 PowerShell 历史记录里：

   ```powershell
   notepad .env.neon
   ```

   后续命令通过环境变量引用它：

   ```powershell
   $env:NEON_URL = (Get-Content .env.neon -Raw).Trim()
   ```

## 2. 迁移本地数据

先确认本地数据库不超过 Neon 免费版的 1 GB：

```powershell
docker compose exec -T postgres psql -U sazare_user -d sazare -c "select pg_size_pretty(pg_database_size('sazare'));"
```

在容器内导出（不要用 `>` 重定向：Windows PowerShell 会把二进制 dump 当文本重新编码，导致文件损坏）：

```powershell
docker compose exec -T postgres pg_dump -U sazare_user -d sazare --no-owner --no-privileges -Fc -f /tmp/sazare.dump
```

```powershell
docker cp sazare-postgres:/tmp/sazare.dump .\sazare_local.dump
```

用同一个容器里的 `pg_restore` 导入 Neon。单事务执行，中途出错会整体回滚：

```powershell
docker compose exec -T -e NEON_URL postgres sh -c 'pg_restore --no-owner --no-privileges --single-transaction --exit-on-error -d "$NEON_URL" /tmp/sazare.dump'
```

分别在本地和 Neon（`psql "$NEON_URL"`）执行下面的查询，两边结果应完全一致。Neon 的默认排序规则与本地不同，结果行的先后顺序可能不一样，按表名对照即可：

```sql
select 'questions' as table_name, count(*) from questions
union all select 'question_tags', count(*) from question_tags
union all select 'question_answers', count(*) from question_answers
union all select 'question_embeddings', count(*) from question_embeddings
union all select 'user_answers', count(*) from user_answers
union all select 'user_answer_errors', count(*) from user_answer_errors
union all select 'review_cards', count(*) from review_cards
union all select 'review_attempts', count(*) from review_attempts
union all select 'tags', count(*) from tags
union all select 'error_types', count(*) from error_types
order by table_name;
```

`sazare_local.dump` 是迁移前的完整备份，请妥善保存，不要提交到 Git。

## 3. 准备 GCP 资源

```powershell
$Project = '<你的项目 ID>'
$Region = 'us-east4'
$Repo = "$Region-docker.pkg.dev/$Project/sazare"
gcloud config set project $Project
gcloud services enable run.googleapis.com artifactregistry.googleapis.com secretmanager.googleapis.com cloudbuild.googleapis.com
```

创建镜像仓库，并配置清理策略：只保留最近 2 个镜像，其余删除：

```powershell
gcloud artifacts repositories create sazare --repository-format=docker --location=$Region
```

```powershell
@'
[
  {"name": "keep-latest-2", "action": {"type": "Keep"}, "mostRecentVersions": {"keepCount": 2}},
  {"name": "delete-others", "action": {"type": "Delete"}, "condition": {"tagState": "any"}}
]
'@ | Set-Content -Encoding ascii .\cleanup-policy.json
gcloud artifacts repositories set-cleanup-policies sazare --location=$Region --policy=.\cleanup-policy.json --no-dry-run
Remove-Item .\cleanup-policy.json
```

### 创建密钥

数据库用户名、连接地址不算机密，用普通环境变量传入；只有 4 个值放进 Secret Manager，控制在免费的 6 个版本以内。
如果文本功能使用 OpenAI（`AI_PROVIDER=openai`），再加一个 `sazare-openai-api-key`，共 5 个。

下面的函数把值写进临时文件再上传。不要用管道传值：Windows PowerShell 会在末尾追加换行符，导致口令不匹配。

```powershell
function New-SazareSecret([string]$Name, [string]$Value) {
    $file = New-TemporaryFile
    [IO.File]::WriteAllText($file.FullName, $Value)
    gcloud secrets create $Name --data-file=$($file.FullName)
    Remove-Item $file.FullName
}

function New-RandomSecret([int]$Bytes) {
    $buffer = New-Object byte[] $Bytes
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($buffer)
    return [Convert]::ToBase64String($buffer)
}

$AccessPassword = New-RandomSecret 24
New-SazareSecret 'sazare-access-password' $AccessPassword
New-SazareSecret 'sazare-remember-me-key' (New-RandomSecret 48)
New-SazareSecret 'sazare-db-password' '<Neon 密码>'
New-SazareSecret 'sazare-google-ai-api-key' '<Gemini API Key>'
"登录口令：$AccessPassword"   # 记到密码管理器里
```

说明：

- 登录口令至少 16 位，remember-me 密钥至少 32 位，否则应用拒绝启动。应用没有登录失败限流，安全性全靠口令足够长。
- 轮换密钥时，用 `gcloud secrets versions add` 添加新版本，再用 `gcloud secrets versions destroy` 销毁旧版本，否则会超出免费的 6 个版本。
- 更换 remember-me 密钥或登录口令，所有设备都需要重新登录。

允许 Cloud Run 的运行身份读取这些密钥。按单个密钥授权，不影响项目里的其他密钥：

```powershell
$ProjectNumber = gcloud projects describe $Project --format='value(projectNumber)'
foreach ($name in 'sazare-access-password', 'sazare-remember-me-key', 'sazare-db-password', 'sazare-google-ai-api-key') {
    gcloud secrets add-iam-policy-binding $name --member="serviceAccount:$ProjectNumber-compute@developer.gserviceaccount.com" --role=roles/secretmanager.secretAccessor
}
```

## 4. 构建镜像

用 Cloud Build 构建并推送。`.gcloudignore` 沿用 `.gitignore` 和 `.dockerignore` 的规则，`.env*` 不会被上传，可以先用 `gcloud meta list-files-for-upload .` 确认：

```powershell
$Tag = git rev-parse --short HEAD
gcloud builds submit --region=$Region --tag "$Repo/sazare:$Tag" --timeout=30m
```

Cloud Build 会把源码包存到 `gs://<项目 ID>_cloudbuild` 存储桶，这个桶不在 Always Free 范围内。构建完成后建议加一条生命周期规则，自动删除 7 天前的源码包：

```powershell
@'
{"rule": [{"action": {"type": "Delete"}, "condition": {"age": 7}}]}
'@ | Set-Content -Encoding ascii .\lifecycle.json
gcloud storage buckets update "gs://$($Project)_cloudbuild" --lifecycle-file=.\lifecycle.json
Remove-Item .\lifecycle.json
```

也可以在本地构建后直接推送，不经过 Cloud Build：

```powershell
gcloud auth configure-docker "$Region-docker.pkg.dev"
docker build -t "$Repo/sazare:$Tag" .
docker push "$Repo/sazare:$Tag"
```

## 5. 部署

```powershell
gcloud run deploy sazare `
  --image "$Repo/sazare:$Tag" `
  --region $Region `
  --allow-unauthenticated `
  --memory 1Gi --cpu 1 --cpu-boost `
  --min-instances 0 --max-instances 1 `
  --timeout 360 `
  --set-env-vars "SPRING_DATASOURCE_URL=jdbc:postgresql://ep-xxx.us-east-1.aws.neon.tech/neondb?sslmode=require,SPRING_DATASOURCE_USERNAME=neondb_owner,APP_ACCESS_USERNAME=sazare,SESSION_COOKIE_SECURE=true" `
  --set-secrets "SPRING_DATASOURCE_PASSWORD=sazare-db-password:latest,GOOGLE_AI_API_KEY=sazare-google-ai-api-key:latest,APP_ACCESS_PASSWORD=sazare-access-password:latest,APP_REMEMBER_ME_KEY=sazare-remember-me-key:latest"
```

文本功能使用 OpenAI 时，在 `--set-env-vars` 里加上 `AI_PROVIDER=openai` 和模型名，在 `--set-secrets` 里加上 `OPENAI_API_KEY=sazare-openai-api-key:latest`。`.env` 里的其他非密钥配置（如 `SPEECH_TRANSCRIPTION_MODE`、模型名）也要同样带上。

参数说明：

- `--allow-unauthenticated`：访问控制由应用内的口令登录负责（Spring Security）。
- `--max-instances 1`：防止意外扩容，同时是费用上限。
- `--timeout 360`：覆盖 AI 请求最长 300 秒的超时。
- `SESSION_COOKIE_SECURE=true`：让 `JSESSIONID` 带上 `Secure`，只通过 HTTPS 发送。
- 不要设置 `DB_POOL_MIN_IDLE`：保持 0 才能让 Neon 在空闲时挂起。常驻连接会让 Neon 一个月用掉约 186 CU 小时，超过免费的 100。

部署完成后打开命令输出的 `https://sazare-xxx.run.app`：

1. 未登录时应跳转到登录页，用户名 `sazare`，口令为上面生成的值。
2. 登录后核对历史作答、复习卡片。
3. 实测 AI 出题、评分，以及手机麦克风语音转写。

后续更新只需重新执行第 4、5 步；第 5 步可简化为 `gcloud run deploy sazare --image "$Repo/sazare:$Tag" --region $Region`，其余配置会保留。
配置第 6 节的自动部署后，合并到 `main` 就会自动更新，不需要再手动执行。

## 6. 可选：合并后自动部署

`.github/workflows/ci.yml` 的 `deploy` 任务在推送到 `main` 且前后端测试都通过后，构建镜像并部署到已有的 Cloud Run 服务。
GitHub 通过 Workload Identity Federation 换取短期凭证，不需要保存服务账号密钥。先手动完成第 1～5 步，再执行一次下面的授权。

```powershell
$ProjectNumber = gcloud projects describe $Project --format='value(projectNumber)'
$RepoId = gh api repos/simokuzure/sazare --jq .id
$Deployer = "github-deploy@$Project.iam.gserviceaccount.com"
$Pool = "projects/$ProjectNumber/locations/global/workloadIdentityPools/github"
gcloud services enable sts.googleapis.com iamcredentials.googleapis.com
gcloud iam service-accounts create github-deploy --display-name='GitHub Actions deploy'
```

只信任本仓库 `main` 分支的运行：

```powershell
gcloud iam workload-identity-pools create github --location=global
gcloud iam workload-identity-pools providers create-oidc sazare --location=global --workload-identity-pool=github `
  --issuer-uri='https://token.actions.githubusercontent.com' `
  --attribute-mapping='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id' `
  --attribute-condition="assertion.repository_id=='$RepoId' && assertion.ref=='refs/heads/main'"
gcloud iam service-accounts add-iam-policy-binding $Deployer --role=roles/iam.workloadIdentityUser `
  --member="principalSet://iam.googleapis.com/$Pool/attribute.repository_id/$RepoId"
```

部署账号只能推送 `sazare` 镜像、更新 `sazare` 服务，并让服务以原有身份运行：

```powershell
gcloud artifacts repositories add-iam-policy-binding sazare --location=$Region --member="serviceAccount:$Deployer" --role=roles/artifactregistry.writer
gcloud run services add-iam-policy-binding sazare --region=$Region --member="serviceAccount:$Deployer" --role=roles/run.developer
gcloud iam service-accounts add-iam-policy-binding "$ProjectNumber-compute@developer.gserviceaccount.com" --member="serviceAccount:$Deployer" --role=roles/iam.serviceAccountUser
```

最后把 3 个标识存到 GitHub。它们不是密码，存成 Secret 是为了不在公开日志里显示：

```powershell
gh secret set GCP_PROJECT_ID --body $Project
gh secret set GCP_WORKLOAD_IDENTITY_PROVIDER --body "$Pool/providers/sazare"
gh secret set GCP_SERVICE_ACCOUNT --body $Deployer
```

注意：

- 数据库迁移会随部署自动执行。合并包含新迁移文件的 PR 之前，先按第 9 节备份 Neon。
- 仓库是公开的，不要在工作流日志里输出服务地址，也不要把数据库备份上传为构建产物。
- 部署失败时线上继续使用旧版本，修正后重新推送，或在 GitHub 的 Actions 页面重新运行。

## 7. 可选：试用期内消除冷启动

试用期内可以常驻 1 个实例，费用由赠金支付：

```powershell
gcloud run services update sazare --region $Region --min-instances 1
```

它只能消除 Java 的启动时间：Neon 仍会在 5 分钟无查询后挂起，下一条查询需要约 1 秒唤醒。
按请求计费时，空闲实例的 CPU 同样被限流，后台标签补全仍依赖启动补偿。

**试用到期前**务必切回 0，否则升级为付费账号后会持续扣费：

```powershell
gcloud run services update sazare --region $Region --min-instances 0
```

## 8. 预算提醒与到期处理

1. 创建只覆盖本项目的月度预算，金额约 5 美元（结算账号币种为日元时填 800 JPY），提醒阈值设为 20%、100% 和预测 100%。抵扣项只保留免费额度和折扣，**不计入试用赠金**，否则赠金抵扣后的净额始终为 0，提醒永远不会触发：

   ```powershell
   gcloud services enable billingbudgets.googleapis.com
   gcloud billing budgets create --billing-account=<结算账号 ID> --display-name=sazare-monthly `
     --budget-amount=800JPY --calendar-period=month --filter-projects=projects/<项目 ID> `
     --credit-types-treatment=include-specified-credits `
     --filter-credit-types=DISCOUNT,FREE_TIER,SUSTAINED_USAGE_DISCOUNT,COMMITTED_USAGE_DISCOUNT,COMMITTED_USAGE_DISCOUNT_DOLLAR_BASE,SUBSCRIPTION_BENEFIT `
     --threshold-rule=percent=0.2 --threshold-rule=percent=1.0 --threshold-rule=percent=1.0,basis=forecasted-spend
   ```

   预算只发邮件，不会停服务。
2. 在日历中设置试用到期前一周的提醒：升级为付费账号，并确认 `min-instances` 为 0。

## 9. 日常运维

### 数据库结构变更

表结构由 Flyway 管理。在 `backend/src/main/resources/db/migration/` 新增 `V3__<说明>.sql` 这类文件，重新构建并部署即可：新实例启动时会先在 Neon 上执行尚未执行的迁移，再开始接收请求。本地后端启动时同样会迁移本地库。

- 已执行过的迁移文件不要再改，Flyway 会校验其内容，改了会导致启动失败。
- 迁移失败时新版本启动不起来，Cloud Run 会继续使用上一个版本，线上不受影响。修正后重新部署即可。
- 从本地库迁过去的 Neon 没有迁移记录，第一次启动时 Flyway 会按配置把它登记为 V2 基线，不会重跑建表和默认数据。

### 把 Neon 数据备份到本地

`pg_dump` 不能导出比自己版本更高的服务器，本地容器是 16，所以要用与 Neon 主版本一致的客户端镜像（下面以 18 为例）：

```powershell
$env:NEON_URL = (Get-Content .env.neon -Raw).Trim()
$Backup = 'C:\Users\Administrator\Documents\Codex\sazare-backups'
docker run --rm -e NEON_URL -v "${Backup}:/backup" postgres:18-alpine sh -c 'pg_dump "$NEON_URL" --no-owner --no-privileges -Fc -f /backup/neon-$(date +%Y%m%d).dump'
```

### 后台标签补全

复习衍生题的标签由 AI 在后台补全。Cloud Run 按请求计费时，响应返回后 CPU 会被限流，补全可能中断。
应用每次启动时会重新补全缺少标签的复习题（每次最多 50 道），所以最迟在下次冷启动后补齐。

### 本地验证镜像

```powershell
docker build -t sazare .
docker run --rm -p 8080:8080 `
  -e SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/sazare `
  -e APP_ACCESS_PASSWORD=local-test-password-123 `
  -e APP_REMEMBER_ME_KEY=local-test-remember-me-key-0123456789 `
  sazare
```

打开 <http://localhost:8080>，应先跳转到登录页（用户名 `sazare`）。

### 清理本地旧的 Redis 容器

项目已不再使用 Redis，旧容器和数据卷可以删除：

```powershell
docker rm -f sazare-redis
docker volume ls --filter name=redis_data
```

确认卷名后再执行 `docker volume rm <卷名>`。
