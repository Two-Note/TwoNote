package org.twonote.api

/**
 * Exception thrown by the [TwoNoteKernel] when a security or permission boundary is violated.
 *
 * This usually occurs in the following scenarios:
 * 1. A plugin attempts to invoke a capability marked as [CapabilityVisibility.PRIVATE]
 *    from a different namespace.
 * 2. A plugin attempts to invoke a [CapabilityVisibility.PROTECTED] capability
 *    without declaring it in its [org.twonote.api.plugin.PluginMeta.capabilities].
 * 3. A plugin attempts to publish an event to a Topic that does not match
 *    the patterns in its [org.twonote.api.plugin.PluginMeta.publishedEvents] (see [TopicMatcher]).
 * 3. A plugin attempts to listen to a Topic that does not match
 *    the patterns in its [org.twonote.api.plugin.PluginMeta.subscribedEvents] (see [TopicMatcher]).
 *
 * @param string A descriptive message explaining the specific security violation.
 */
class SecurityException(string: String) : Exception(string)
