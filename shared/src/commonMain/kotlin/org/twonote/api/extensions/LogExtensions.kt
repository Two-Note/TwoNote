package org.twonote.api.extensions

import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.LogLevel
import org.twonote.api.models.LogRequest

/**
 * Logs a VERBOSE message via the kernel's `org.twonote.system.log` capability.
 * The caller's namespace is automatically injected as context by the kernel.
 */
suspend fun TwoNoteKernel.logV(message: String) =
    sendRequest<Unit>("org.twonote.system", "log", LogRequest(LogLevel.VERBOSE, message))

/**
 * Logs a DEBUG message via the kernel's `org.twonote.system.log` capability.
 * The caller's namespace is automatically injected as context by the kernel.
 */
suspend fun TwoNoteKernel.logD(message: String) =
    sendRequest<Unit>("org.twonote.system", "log", LogRequest(LogLevel.DEBUG, message))

/**
 * Logs an INFO message via the kernel's `org.twonote.system.log` capability.
 * The caller's namespace is automatically injected as context by the kernel.
 */
suspend fun TwoNoteKernel.logI(message: String) =
    sendRequest<Unit>("org.twonote.system", "log", LogRequest(LogLevel.INFO, message))

/**
 * Logs a WARN message via the kernel's `org.twonote.system.log` capability.
 * The caller's namespace is automatically injected as context by the kernel.
 */
suspend fun TwoNoteKernel.logW(message: String) =
    sendRequest<Unit>("org.twonote.system", "log", LogRequest(LogLevel.WARN, message))

/**
 * Logs an ERROR message via the kernel's `org.twonote.system.log` capability.
 * The caller's namespace is automatically injected as context by the kernel.
 *
 * @param throwable Optional throwable whose stack trace is appended to the message.
 */
suspend fun TwoNoteKernel.logE(message: String, throwable: Throwable? = null) {
    val fullMessage = if (throwable != null) "$message\n${throwable.stackTraceToString()}" else message
    sendRequest<Unit>("org.twonote.system", "log", LogRequest(LogLevel.ERROR, fullMessage))
}
