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
Res 200: UserDto = {id, username, nickname, themeColor?, anniversaryDate?, anniversaryLabel?}

## POST /auth/refresh
Req: {"refresh": "..."}  Res 200: {"access", "refresh"}
Err: 401 bad_refresh（过期/伪造/类型错统一 401，客户端据此回登录页）
