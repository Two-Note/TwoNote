package org.twonote.kernel

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.twonote.api.contracts.ContractRegistration
import org.twonote.api.contracts.ContractResolutionRequest
import org.twonote.api.contracts.SetActiveContractRequest
import org.twonote.api.models.*
import kotlin.reflect.KClass

/**
 * Shared JSON configuration for cross-boundary (Kotlin <-> Wasm) capability and event serialization.
 */
val kernelJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Internal marker wrapper indicating a raw JSON payload sent across the Wasm boundary.
 */
internal data class JsonCapabilityPayload(val rawJson: String)

/**
 * Fallback lookup for common KMP-safe serializers when a capability was registered
 * without capturing reified `KSerializer` instances.
 */
internal object BuiltInCapabilitySerializers {
    private val map: Map<KClass<*>, KSerializer<*>> = mapOf(
        String::class to String.serializer(),
        Boolean::class to Boolean.serializer(),
        Int::class to Int.serializer(),
        Long::class to Long.serializer(),
        Double::class to Double.serializer(),
        Unit::class to Unit.serializer(),
        LogLevel::class to LogLevel.serializer(),
        LogRequest::class to LogRequest.serializer(),
        FileOperation::class to FileOperation.serializer(),
        FileWriteRequest::class to FileWriteRequest.serializer(),
        FileRenameRequest::class to FileRenameRequest.serializer(),
        FileEvent::class to FileEvent.serializer(),
        Workspace::class to Workspace.serializer(),
        EditorOpenRequest::class to EditorOpenRequest.serializer(),
        ModeChangeRequest::class to ModeChangeRequest.serializer(),
        LayerRegistrationResult::class to LayerRegistrationResult.serializer(),
        LayerType::class to LayerType.serializer(),
        LayerPluginInfo::class to LayerPluginInfo.serializer(),
        CreateDocumentRequest::class to CreateDocumentRequest.serializer(),
        SettingScope::class to SettingScope.serializer(),
        SettingType::class to SettingType.serializer(),
        UIHint::class to UIHint.serializer(),
        SettingRequest::class to SettingRequest.serializer(),
        ContractRegistration::class to ContractRegistration.serializer(),
        ContractResolutionRequest::class to ContractResolutionRequest.serializer(),
        SetActiveContractRequest::class to SetActiveContractRequest.serializer(),
    )

    @Suppress("UNCHECKED_CAST")
    fun <T> find(kClass: KClass<*>): KSerializer<T>? = map[kClass] as? KSerializer<T>

    val stringListSerializer: KSerializer<List<String>> = ListSerializer(String.serializer())
}
