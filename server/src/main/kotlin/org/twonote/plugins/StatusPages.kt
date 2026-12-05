package org.twonote.plugins

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.NotFoundException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import org.twonote.models.ApiError
import org.twonote.repositories.AccessDeniedException
import org.twonote.repositories.ConflictException
import org.twonote.routes.InvalidRequestException

/**
 * Installs Ktor's [StatusPages] plugin with consistent [ApiError] JSON responses
 * for domain and HTTP errors.
 */
fun Application.configureStatusPages() {
    install(StatusPages) {
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respond(
                HttpStatusCode.NotFound,
                ApiError(
                    status = HttpStatusCode.NotFound.value,
                    code = "NOT_FOUND",
                    message = "The requested resource was not found.",
                ),
            )
        }
        status(HttpStatusCode.Forbidden) { call, _ ->
            call.respond(
                HttpStatusCode.Forbidden,
                ApiError(
                    status = HttpStatusCode.Forbidden.value,
                    code = "FORBIDDEN",
                    message = "You do not have permission to access this resource.",
                ),
            )
        }
        exception<InvalidRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(
                    status = HttpStatusCode.BadRequest.value,
                    code = "BAD_REQUEST",
                    message = cause.message ?: "Invalid request",
                ),
            )
        }
        exception<BadRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(
                    status = HttpStatusCode.BadRequest.value,
                    code = "BAD_REQUEST",
                    message = cause.message ?: "Invalid request",
                ),
            )
        }
        exception<ConflictException> { call, cause ->
            call.respond(
                HttpStatusCode.Conflict,
                ApiError(
                    status = HttpStatusCode.Conflict.value,
                    code = "CONFLICT",
                    message = cause.message ?: "Conflict",
                ),
            )
        }
        exception<NotFoundException> { call, cause ->
            call.respond(
                HttpStatusCode.NotFound,
                ApiError(
                    status = HttpStatusCode.NotFound.value,
                    code = "NOT_FOUND",
                    message = cause.message ?: "Resource not found",
                ),
            )
        }
        exception<AccessDeniedException> { call, _ ->
            call.respond(
                HttpStatusCode.Forbidden,
                ApiError(
                    status = HttpStatusCode.Forbidden.value,
                    code = "FORBIDDEN",
                    message = "You do not have permission to access this resource.",
                ),
            )
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Unhandled exception", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError(
                    status = HttpStatusCode.InternalServerError.value,
                    code = "INTERNAL_SERVER_ERROR",
                    message = cause.message ?: "An unexpected error occurred.",
                ),
            )
        }
    }
}
