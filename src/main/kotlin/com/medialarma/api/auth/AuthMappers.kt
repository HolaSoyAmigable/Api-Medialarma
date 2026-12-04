package com.medialarma.api.auth

import com.medialarma.api.users.toResponse

private const val TOKEN_TYPE = "Bearer"

fun Session.toTokensResponse() = TokensResponse(accessToken, refreshToken, TOKEN_TYPE, expiresIn)

fun AuthResult.toResponse() = AuthResponse(user.toResponse(), session.toTokensResponse())