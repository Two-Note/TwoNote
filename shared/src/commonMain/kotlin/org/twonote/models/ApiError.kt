package org.twonote.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName



@Serializable
data class ApiError(
    val status: Int,
    val code: String = "UNKNOWN_ERROR",
    val message: String = "An unexpected error occurred.",
)