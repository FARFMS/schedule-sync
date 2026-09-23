# schedule-sync API 契约

Base: http://<host>:8080/api  ·  认证: `Authorization: Bearer <access>`
错误信封: `{"error": {"code": "...", "message": "..."}}`

## POST /auth/register
Req: {"username": "a_z0-9 3-32位小写", "password": "≥6位", "nickname": "..."}
Res 200: {"access": "...", "refresh": "...", "user": UserDto}
Err: 400 username_taken / weak_password（bad_request 信封）

## POST /auth/login
Req: {"username", "password"}  Res 200: 同上  Err: 401 bad_credentials

## GET /me  (需 access)
Res 200: {"user": UserDto, "pairId": 1|null, "partnerNickname": "..."|null}
Err: 400 bad_request（用户不存在——token 存续期内用户被删）
UserDto = {id, username, nickname, themeColor?, anniversaryDate?, anniversaryLabel?}

## POST /auth/refresh
Req: {"refresh": "..."}  Res 200: {"access", "refresh"}
Err: 401 bad_refresh（过期/伪造/类型错统一 401，客户端据此回登录页）

## POST /pair/invite (需 access)
Res 200: {"code": "8位码", "paired": false|true}   幂等：已有 open 码复用
## POST /pair/claim (需 access)
Req {"code"}  Res 200: {"pairId", "partnerNickname"}
Err: 404 not_found / 409 cannot_claim_own·code_used·already_paired
配对成功时服务端初始化 sync_meta(version=1)

## GET /schedule?term=X  (需 access，已配对)
Res 200: {"scheduleVersion": N, "courses": [CourseDto...]}   term 缺省返回全部学期
CourseDto = {id, name, teacher, location, note, dayOfWeek, periodStart, periodEnd,
             weekKind, weekStart, weekEnd, colorIndex, colorLocked, term, source, lastModified}
Err: 401 unauthorized / 403 unpaired
示例:
{"scheduleVersion": 3,
 "courses": [{"id": 1, "name": "数据结构", "teacher": "王", "location": "三教201", "note": null,
   "dayOfWeek": 3, "periodStart": 1, "periodEnd": 2,
   "weekKind": "range", "weekStart": 3, "weekEnd": 14,
   "colorIndex": 2, "colorLocked": false, "term": "2026-2", "source": "manual",
   "lastModified": "2026-09-23T04:05:06Z"}]}

## POST /schedule/courses  (需 access，已配对)
Req: {"name", "teacher"?, "location"?, "note"?, "dayOfWeek": 1-7, "periodStart", "periodEnd",
      "weekKind": "every|odd|even|range", "weekStart"?, "weekEnd"?, "term",
      "colorIndex"?, "colorLocked": false, "source": "manual"}
colorIndex: 0-7（负值/越界 → 400 bad_request；null=服务端定色）
Res 201: CourseDto（服务端定色：colorIndex 显式则直接采用，否则 ColorPicker 算法定色；同事务 scheduleVersion+1）
Err: 400 bad_request（课名/dayOfWeek/节次/weekKind/range 周次/term 校验失败）/ 403 unpaired
注: weekKind="range" 必须给出合法 weekStart/weekEnd 且 weekStart<=weekEnd；其余 weekKind 可省略（null）

## PATCH /schedule/courses/{id}  (需 access，已配对)
Req: 同 POST（全量替换语义）
colorIndex: 0-7（负值/越界 → 400 bad_request；null=服务端定色）
Res 200: CourseDto（非 locked 且时段/星期/学期变化 → 自动重染色；colorIndex 显式则优先；同事务 scheduleVersion+1）
Err: 404 course_not_found（课程不存在或不属于你的 pair，含跨 pair 越权）/ 400 / 403

## DELETE /schedule/courses/{id}  (需 access，已配对)
Res 204 No Content（同事务 scheduleVersion+1）
Err: 404 course_not_found（跨 pair 越权同为 404）/ 403 / 400 bad_request（id 非法）

同步语义: scheduleVersion 每次课程增/删/改 +1（同事务原子递增）；客户端拉取后对比版本号决定是否刷新。无推送/长连接/轮询端点。
