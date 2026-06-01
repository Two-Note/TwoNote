package org.twonote.kernel.logging

import org.twonote.api.RequestContext

context(ctx: RequestContext)
internal fun logKernelRequest(action: String, result: Result<*>, logger: ILogger) {
    val outcome = if (result.isSuccess) "OK" else "FAIL: ${result.exceptionOrNull()?.message}"
    logger.d("[Kernel] $action [$outcome]", context = ctx.callerNamespace)
}
