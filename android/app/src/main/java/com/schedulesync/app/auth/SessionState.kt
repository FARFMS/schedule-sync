package com.schedulesync.app.auth

enum class SessionState { UNKNOWN, LOGGED_OUT, LOGGED_IN }
class AuthExpiredException(message: String) : Exception(message)
