package org.twonote.api

/**
 * Defines the access control level for a registered capability.
 *
 * When a plugin registers a new capability (like a service, API, or UI component)
 * with the kernel, it must declare how exposed that capability is to the rest of
 * the ecosystem. This allows plugins to encapsulate internal logic while safely
 * exposing public APIs.
 *
 * Violations of these visibility rules at runtime will result in the kernel
 * throwing a [SecurityException].
 */
enum class CapabilityVisibility {
    /**
     * The capability is strictly isolated.
     *
     * It can only be discovered and utilized by plugins where the
     * [RequestContext.callerNamespace] matches the registering plugin's namespace.
     */
    PRIVATE,

    /**
     * The capability is restricted but accessible.
     *
     * To invoke this, an external plugin MUST include the full namespaced action
     * string (or a matching wildcard pattern) in its [org.twonote.api.plugin.PluginMeta.capabilities] list.
     */
    PROTECTED,

    /**
     * The capability is globally accessible.
     *
     * Any loaded plugin in the [TwoNoteKernel] can discover and utilize this
     * capability without prior declaration. This is typically used for foundational
     * system services (e.g., logging, core UI formatting).
     */
    PUBLIC
}
