package org.twonote.shared

// TODO: Add visibilities to all capabilities
enum class CapabilityVisibility {
    PRIVATE, // Only same namespace
    PROTECTED, // Only explicitly declared in metadata
    PUBLIC // Anyone
}