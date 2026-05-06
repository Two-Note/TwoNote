package org.twonote.processor

import com.google.devtools.ksp.processing.*
import com.google.devtools.ksp.symbol.*

class PluginProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger
) : SymbolProcessor {

    override fun process(resolver: Resolver): List<KSAnnotated> {
        val symbols = resolver.getSymbolsWithAnnotation("org.twonote.api.plugin.AutoPlugin")
        val classSymbols = symbols.filterIsInstance<KSClassDeclaration>()

        classSymbols.forEach { symbol ->
            val className = symbol.qualifiedName?.asString() ?: return@forEach

            try {
                val file = codeGenerator.createNewFileByPath(
                    dependencies = Dependencies(false, symbol.containingFile!!),
                    path = "META-INF/twonote/$className",
                    extensionName = ""
                )
                file.write(className.toByteArray())
                file.close()
            } catch (e: Exception) {
                // Ignore if KSP runs multiple rounds and tries to recreate it
            }
        }
        return emptyList()
    }
}