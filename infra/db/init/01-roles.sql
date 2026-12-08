-- 仅用于本地 Docker 开发环境：创建非超级用户的运行角色。
-- 密码通过容器环境变量 CDAGENT_DB_PASSWORD 注入，脚本内不保存明文。
\getenv app_user CDAGENT_DB_USERNAME
\getenv app_password CDAGENT_DB_PASSWORD
\getenv db_name POSTGRES_DB

CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password' NOSUPERUSER NOBYPASSRLS;
GRANT CONNECT ON DATABASE :"db_name" TO :"app_user";
GRANT USAGE ON SCHEMA public TO :"app_user";

