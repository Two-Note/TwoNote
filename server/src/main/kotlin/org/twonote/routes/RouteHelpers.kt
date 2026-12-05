package org.twonote.routes

import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import org.twonote.repositories.AccessDeniedException
import org.twonote.repositories.UserRepository
import org.twonote.repositories.UserRow
import org.twonote.repositories.WorkspaceRepository
import java.util.Base64
import java.util.UUID

/** Thrown when a client supplies malformed path/query/body parameters (mapped to HTTP 400). */
class InvalidRequestException(message: String) : Exception(message)

/**
 * Extracts the authenticated OIDC subject from the JWT principal and resolves
 * (or provisions) the corresponding [UserRow].
 */
internal fun ApplicationCall.requireUser(users: UserRepository): UserRow {
    val sub = principal<JWTPrincipal>()?.payload?.subject
        ?.takeIf { it.isNotBlank() }
        ?: throw InvalidRequestException("Missing JWT subject claim")
    return users.findOrCreateByOidcSub(sub)
}

/**
 * Parses path parameter [name] as a [UUID], throwing [InvalidRequestException]
 * (HTTP 400) if missing or malformed.
 */
internal fun ApplicationCall.requireUuidParam(name: String): UUID {
    val raw = parameters[name] ?: throw InvalidRequestException("Missing path parameter '$name'")
    return parseUuidOrThrow(raw, name)
}

/** Parses [raw] as a [UUID], throwing [InvalidRequestException] on failure. */
internal fun parseUuidOrThrow(raw: String, fieldName: String): UUID =
    runCatching { UUID.fromString(raw) }
        .getOrElse { throw InvalidRequestException("Invalid UUID for '$fieldName'") }

/** Decodes a base64 string, throwing [InvalidRequestException] if malformed. */
internal fun String.decodeBase64OrThrow(fieldName: String): ByteArray =
    runCatching { Base64.getDecoder().decode(this) }
        .getOrElse { throw InvalidRequestException("Invalid base64 for '$fieldName'") }

/** Encodes raw bytes to a standard base64 string. */
internal fun ByteArray.encodeBase64(): String = Base64.getEncoder().encodeToString(this)

/** Verifies [userId] is a member of [workspaceId], throwing [AccessDeniedException] otherwise. */
internal fun assertWorkspaceAccess(
    workspaces: WorkspaceRepository,
    workspaceId: UUID,
    userId: UUID,
) {
    if (!workspaces.isMember(workspaceId, userId)) throw AccessDeniedException()
}
