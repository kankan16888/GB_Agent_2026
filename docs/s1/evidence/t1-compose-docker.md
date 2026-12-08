# S1-T1 Docker Compose 校验（BLOCKED）

状态：`BLOCKED`

原因：本机 Docker Desktop 无法启动，且 `docker` 命令不在 PATH，见 `t0-docker-install.md`。Compose 相关运行验证记 `BLOCKED`，不记 PASS。

## 原始输出

```text
docker : 无法将“docker”项识别为 cmdlet、函数、脚本文件或可运行程序的名称。请检查名称的拼写，如果包括路径，请确保路径正确，然后再试一次。
所在位置 行:15 字符: 960
+ ... PROMPT = '0'; $env:PAGER = 'more'; $env:TERM = 'dumb'; docker compose ...
+                                                            ~~~~~~
    + CategoryInfo          : ObjectNotFound: (docker:String) [], CommandNotFoundException
    + FullyQualifiedErrorId : CommandNotFoundException
```

## 已完成的替代验证

`npm --prefix infra run validate` 用 `yaml` 解析 `infra/docker-compose.yml`，并校验其中引用的全部 `${VAR...}` 均在 `infra/.env.example` 中声明，结果见 `t1-compose-static.txt`，状态 `PASS`。

## 未验证的部分

- 镜像拉取、容器启动、健康检查、服务编排与网络连通性。
- `docker compose config` 的最终渲染结果。
- 后端镜像构建（`backend/Dockerfile` 尚未在 S1-T1 提供，计划在后续任务补充）。
