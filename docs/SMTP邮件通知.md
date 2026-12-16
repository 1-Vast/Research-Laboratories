# 预约和任务邮件通知

## 课堂演示

按 [README](../README.md#95-docker-compose-本地演示) 配好本地演示环境，在仓库根目录执行 `docker compose up -d --build`。打开 [LabFlow](http://localhost:8080) 和 [Mailpit](http://127.0.0.1:8025)。Mailpit 汇总所有演示收件人，查看每封邮件的 To 字段即可核对。使用虚构账号和内容，避免在共享设备上保留收件记录。

1. 用 `researcher_a` 在实验室 A 申请未来时段，等几秒再查看 `pi@labflow.test` 的待审批邮件。若先完成了审批，后台会跳过过时的待审批通知。
2. 用 `pi` 通过或驳回。查看 `researcher_a@labflow.test` 的结果邮件。取消预约时，同一实验室仍有审批权限的其他 PI 收到通知。
3. 在已立项的项目中，由负责人给项目成员分派任务。受派人收到邮件后开始并提交任务。负责人验收或退回，受派人收到结果。若受派人是负责人本人，则由 PI 验收。
4. 检查每封邮件只发给一个地址，只有事件摘要、业务编号和登录链接。预约用途、任务标题与内容、评语、附件及令牌均不应出现在邮件中。

## 重试与排查

在一次性演示环境执行 `docker compose stop mailpit`，提交一条新预约并保留待审批状态。确认业务正常提交，再查看下方队列。首次出现 `attempts=1` 后及时执行 `docker compose start mailpit`，等待重试，然后检查收件箱和队列。

```bash
docker compose exec -T database psql -U labflow -d labflow -c "select id,kind,object_id,recipient_id,state,attempts,available_at,last_error from mail_outbox order by id desc limit 10"
```

- 业务事务写入 `mail_outbox`，回滚后没有可投递记录。类型、业务编号、版本和收件用户共同去重。普通启动关闭邮件时不会生成新的投递记录。
- 后台每 3 秒检查队列，单批最多 20 条。每次投递重新核对账号、权限、实验室关系、业务归属、适用状态和当前邮箱。条件不满足记为 `SKIPPED`。
- 领取后标记 `SENDING`，成功后记为 `SENT`。失败后等待 10 秒和 60 秒再试，最多尝试 3 次。最终失败记为 `FAILED`，仅记录异常类型。此时需人工排查，恢复服务不会自动重发已终止的任务。
- 进程中断后，超出 120 秒的领取记录可重新处理。若 SMTP 已收件但进程在写回状态前中断，重试可能产生重复邮件。最终业务状态以登录后看到的记录为准。

## 配置边界

Compose 默认启用邮件，SMTP 地址固定为内网 `mailpit:1025`，没有配置外部转发。收件箱只映射到本机，可通过 `MAILPIT_PORT` 调整端口。收件箱不持久化，队列保存在应用数据库。演示环境不应对公网开放。

直接运行后端默认关闭邮件。若单独运行本机 Mailpit，设置以下 PowerShell 进程环境变量后按常规方式启动后端。独立后端不能直接连接 Compose 内网地址。

```powershell
$env:LABFLOW_MAIL_ENABLED = 'true'
$env:SMTP_HOST = '127.0.0.1'
$env:SMTP_PORT = '1025'
$env:SMTP_FROM = 'notifications@labflow.test'
$env:LABFLOW_MAIL_LOGIN_URL = 'http://localhost:5173/login'
```

接入受控服务器时，认证需要 `SMTP_STARTTLS=true`、`SMTP_USERNAME` 和 `SMTP_PASSWORD`。仅支持 STARTTLS 或本地免认证 SMTP，未接入隐式 TLS。登录链接应指向受信任的登录页，不能携带凭据或查询参数。当前邮箱来自用户资料，未做邮箱所有权验证。对外投递前应核验地址和授权，不要把真实密码写入仓库。

## 测试证据

在 `backend` 下运行 `./mvnw "-Dtest=MailDeliveryTest,MailRecipientsTest,SmtpSenderTest,TaskServiceTest" test`。Windows 使用 `.\mvnw.cmd`。测试自动启动隔离 SMTP 接收器，不需外部账号。

另用 Mailpit 1.35.1 和独立 H2 文件库实测。SMTP 断开时创建预约，第一次投递失败后停止后端，启动 Mailpit 并重新启动后端。PI 收到待审通知，申请人收到批准通知，取消后 PI 收到取消通知。核对共 3 封，收件人、业务编号、登录链接和正文范围均符合预期。
