import com.github.javaparser.ParserConfiguration
import com.github.javaparser.StaticJavaParser
import com.github.javaparser.ast.CompilationUnit
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration
import com.github.javaparser.ast.body.TypeDeclaration
import com.github.javaparser.ast.expr.AnnotationExpr
import com.github.javaparser.ast.expr.ArrayInitializerExpr
import com.github.javaparser.ast.expr.ClassExpr
import com.github.javaparser.ast.expr.Expression
import com.github.javaparser.ast.expr.FieldAccessExpr
import com.github.javaparser.ast.expr.NameExpr
import com.github.javaparser.ast.expr.NormalAnnotationExpr
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr
import com.github.javaparser.ast.expr.StringLiteralExpr
import com.github.javaparser.ast.type.ClassOrInterfaceType
import groovy.json.JsonOutput

buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("com.github.javaparser:javaparser-core:3.26.4")
    }
}

plugins {
    id("com.gtnewhorizons.gtnhconvention")
    id("me.champeau.jmh") version "0.7.3"
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

sourceSets {
    named("jmh") {
        compileClasspath += sourceSets["patchedMc"].output
        runtimeClasspath += sourceSets["patchedMc"].output
    }
}

dependencies {
    add("jmhRuntimeOnly", files(sourceSets["patchedMc"].output))
    add("jmhAnnotationProcessor", "net.bytebuddy:byte-buddy:1.15.11")
}

/// Scans the main sources for classes annotated with @AutoMixin and generates the AutoMixins enum from them.
/// Hand-written mixins that need more than @AutoMixin can express go in Mixins.java instead.
abstract class GenerateAutoMixins : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val mixinsPackage: Property<String>

    @get:Input
    abstract val earlyPackage: Property<String>

    @get:Input
    abstract val latePackage: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private data class Entry(
        val name: String,
        val description: String,
        val mixin: String,
        val phase: String,
        val side: String,
        val requiredMods: List<String>,
        val excludedMods: List<String>,
    )

    @TaskAction
    fun generate() {
        StaticJavaParser.getParserConfiguration().languageLevel = ParserConfiguration.LanguageLevel.BLEEDING_EDGE

        val autoMixinFqn = "${mixinsPackage.get()}.AutoMixin"
        val errors = mutableListOf<String>()
        val entries = mutableListOf<Entry>()

        for (file in sources.files.sorted()) {
            // Cheap pre-filter so we only parse files that could contain an @AutoMixin
            if (!file.readText().contains("AutoMixin")) continue

            val cu = StaticJavaParser.parse(file)
            val pkg = cu.packageDeclaration.map { it.nameAsString }.orElse("")

            for (type in cu.types) {
                val auto = type.annotations.firstOrNull { it.nameAsString == "AutoMixin" || it.nameAsString == autoMixinFqn }
                    ?: continue

                try {
                    entries += parseEntry(pkg, type, auto)
                } catch (e: IllegalStateException) {
                    errors += "${file.name}: ${e.message}"
                }
            }
        }

        entries.groupBy { it.name }.filterValues { it.size > 1 }.forEach { (name, dupes) ->
            errors += "Duplicate @AutoMixin name '$name' for mixins: ${dupes.joinToString { it.mixin }}"
        }

        if (errors.isNotEmpty()) {
            throw GradleException("Could not generate AutoMixins:\n  " + errors.joinToString("\n  "))
        }

        val out = outputDir.get().asFile
        out.deleteRecursively()
        val target = out.resolve(mixinsPackage.get().replace('.', '/') + "/AutoMixins.java")
        target.parentFile.mkdirs()
        target.writeText(render(entries.sortedBy { it.name }))
    }

    private fun parseEntry(pkg: String, type: TypeDeclaration<*>, auto: AnnotationExpr): Entry {
        val className = type.nameAsString
        val fqn = if (pkg.isEmpty()) className else "$pkg.$className"

        if (type.annotations.none { it.nameAsString == "Mixin" || it.nameAsString == "org.spongepowered.asm.mixin.Mixin" }) {
            error("$className is annotated with @AutoMixin but not @Mixin")
        }

        val args = annotationArgs(auto)

        val name = args["name"]?.let { stringValue(it) }?.takeIf { it.isNotEmpty() } ?: className
        val description = args["description"]?.let { stringValue(it) } ?: error("$className: @AutoMixin is missing a description")

        // Mixin names are relative to their config's package, so the package determines the phase
        val (phase, configPackage) = when {
            fqn.startsWith("${earlyPackage.get()}.") -> "EARLY" to earlyPackage.get()
            fqn.startsWith("${latePackage.get()}.") -> "LATE" to latePackage.get()
            else -> error("$className must be in ${earlyPackage.get()} or ${latePackage.get()} (it is in $pkg)")
        }

        val side = when (val s = args["side"]?.let { lastIdentifier(it) } ?: "BOTH") {
            "CLIENT" -> "Client"
            "SERVER" -> "Server"
            "BOTH" -> "Common"
            else -> error("$className: unknown side '$s'")
        }

        return Entry(
            name = name,
            description = description,
            mixin = fqn.removePrefix("$configPackage."),
            phase = phase,
            side = side,
            requiredMods = args["requiredMods"]?.let { modList(it) } ?: emptyList(),
            excludedMods = args["excludedMods"]?.let { modList(it) } ?: emptyList(),
        )
    }

    private fun annotationArgs(annotation: AnnotationExpr): Map<String, Expression> = when (annotation) {
        is NormalAnnotationExpr -> annotation.pairs.associate { it.nameAsString to it.value }
        is SingleMemberAnnotationExpr -> mapOf("value" to annotation.memberValue)
        else -> emptyMap()
    }

    private fun stringValue(expr: Expression): String = when (expr) {
        // Kept escaped since it gets written straight back into a Java string literal
        is StringLiteralExpr -> expr.value
        else -> error("expected a string literal, got '$expr'")
    }

    /// `Mod.Angelica`, `Angelica`, and `com.gtnewhorizons.pvnrt.mixins.Mod.Angelica` all become `Angelica`.
    private fun lastIdentifier(expr: Expression): String = when (expr) {
        is FieldAccessExpr -> expr.nameAsString
        is NameExpr -> expr.nameAsString
        else -> error("expected an enum constant, got '$expr'")
    }

    private fun modList(expr: Expression): List<String> = when (expr) {
        is ArrayInitializerExpr -> expr.values.map { lastIdentifier(it) }
        else -> listOf(lastIdentifier(expr))
    }

    private fun render(entries: List<Entry>): String = buildString {
        appendLine("package ${mixinsPackage.get()};")
        appendLine()
        appendLine("import javax.annotation.Nonnull;")
        appendLine()
        appendLine("import com.gtnewhorizon.gtnhmixins.builders.IBaseTransformer;")
        appendLine("import com.gtnewhorizon.gtnhmixins.builders.IMixins;")
        appendLine("import com.gtnewhorizon.gtnhmixins.builders.MixinBuilder;")
        appendLine()
        appendLine("/// GENERATED by the generateAutoMixins gradle task from classes annotated with [AutoMixin]. Do not edit.")
        appendLine("/// Mixins that need custom builder logic should be added to [Mixins] instead.")
        appendLine("public enum AutoMixins implements IMixins {")
        appendLine()

        for (entry in entries) {
            appendLine("    ${entry.name}(new MixinBuilder(\"${entry.description}\")")
            appendLine("        .add${entry.side}Mixins(\"${entry.mixin}\")")
            for (mod in entry.requiredMods) appendLine("        .addRequiredMod(Mod.$mod)")
            for (mod in entry.excludedMods) appendLine("        .addExcludedMod(Mod.$mod)")
            appendLine("        .setPhase(IBaseTransformer.Phase.${entry.phase})),")
        }

        appendLine("    //")
        appendLine("    ;")
        appendLine()
        appendLine("    private final MixinBuilder builder;")
        appendLine()
        appendLine("    AutoMixins(MixinBuilder builder) {")
        appendLine("        this.builder = builder;")
        appendLine("    }")
        appendLine()
        appendLine("    @Nonnull")
        appendLine("    @Override")
        appendLine("    public MixinBuilder getBuilder() {")
        appendLine("        return builder;")
        appendLine("    }")
        appendLine("}")
    }
}

val autoMixinsDir = layout.buildDirectory.dir("generated/sources/autoMixins/java/main")

val generateAutoMixins = tasks.register<GenerateAutoMixins>("generateAutoMixins") {
    group = "build"
    description = "Generates AutoMixins.java from classes annotated with @AutoMixin"

    sources.from(fileTree("src/main/java") { include("**/*.java") })
    mixinsPackage = "com.gtnewhorizons.pvnrt.mixins"
    earlyPackage = "com.gtnewhorizons.pvnrt.mixins.early"
    latePackage = "com.gtnewhorizons.pvnrt.mixins.late"
    outputDir = autoMixinsDir
}

sourceSets.main {
    java.srcDir(generateAutoMixins)
}

/// Generates a JST interface injection config so that interfaces added to Minecraft classes by mixins are visible at
/// compile time (i.e. `block.pvnrt$foo()` instead of `((IBlockExt) block).pvnrt$foo()`).
///
/// An interface is injected when it's declared in the injectedInterfaces source set and a mixin implements it (or
/// extends it, for interface mixins). The patched Minecraft sources are compiled against the injectedInterfaces source
/// set, so those interfaces cannot reference Minecraft classes, must be Java 8, and their methods must be default
/// methods (conventionally throwing) that the mixin overrides.
abstract class GenerateInterfaceInjections : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mixinSources: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val interfaceSources: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        StaticJavaParser.getParserConfiguration().languageLevel = ParserConfiguration.LanguageLevel.BLEEDING_EDGE

        // FQN -> binary name (nested interfaces use $)
        val injectable = mutableMapOf<String, String>()
        // FQN -> abstract methods, which would break the Minecraft recompile
        val abstractMethods = mutableMapOf<String, List<String>>()

        for (file in interfaceSources.files) {
            val cu = StaticJavaParser.parse(file)
            val pkg = cu.packageDeclaration.map { it.nameAsString }.orElse("")

            fun visit(type: TypeDeclaration<*>, fqn: String, binary: String) {
                if (type is ClassOrInterfaceDeclaration && type.isInterface) {
                    injectable[fqn] = binary
                    abstractMethods[fqn] = type.methods.filter { !it.isDefault && !it.isStatic && !it.isPrivate }.map { it.nameAsString }
                }
                type.members.filterIsInstance<TypeDeclaration<*>>().forEach { visit(it, "$fqn.${it.nameAsString}", "$binary\$${it.nameAsString}") }
            }

            cu.types.forEach { visit(it, qualify(pkg, it.nameAsString), qualify(pkg, it.nameAsString)) }
        }

        val errors = mutableListOf<String>()
        val injections = sortedMapOf<String, MutableSet<String>>()

        for (file in mixinSources.files.sorted()) {
            val text = file.readText()
            if (!text.contains("@Mixin")) continue

            val cu = StaticJavaParser.parse(text)
            val pkg = cu.packageDeclaration.map { it.nameAsString }.orElse("")

            for (type in cu.types) {
                if (type !is ClassOrInterfaceDeclaration) continue
                val mixin = type.annotations.firstOrNull { it.nameAsString == "Mixin" || it.nameAsString == "org.spongepowered.asm.mixin.Mixin" }
                    ?: continue

                // Mixin interfaces (accessors/invokers) inherit through extends, mixin classes through implements
                val supers = if (type.isInterface) type.extendedTypes else type.implementedTypes

                try {
                    val interfaces = supers.mapNotNull { injectableInterface(cu, pkg, it, injectable) }
                    if (interfaces.isEmpty()) continue

                    for (target in mixinTargets(cu, pkg, type.nameAsString, mixin)) {
                        if (MC_PREFIXES.none { target.startsWith(it) }) {
                            error("${type.nameAsString} injects ${interfaces.joinToString()} into $target, but only Minecraft, Forge, and FML classes can have interfaces injected")
                        }

                        injections.getOrPut(target.replace('.', '/')) { sortedSetOf() } += interfaces.map { it.replace('.', '/') }
                    }
                } catch (e: IllegalStateException) {
                    errors += "${file.name}: ${e.message}"
                }
            }
        }

        val injected = injections.values.flatten().toSet()
        for ((fqn, methods) in abstractMethods) {
            if (injectable.getValue(fqn).replace('.', '/') in injected && methods.isNotEmpty()) {
                errors += "$fqn: injected interface methods must be default methods (usually throwing), since the Minecraft " +
                    "sources must still compile without the mixin: ${methods.joinToString()}"
            }
        }

        if (errors.isNotEmpty()) {
            throw GradleException("Could not generate interface injections:\n  " + errors.joinToString("\n  "))
        }

        val out = outputFile.get().asFile
        out.parentFile.mkdirs()
        out.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(injections.mapValues { it.value.toList() })) + "\n")
    }

    /// Returns the binary name of the given supertype if it's an injectable interface.
    private fun injectableInterface(cu: CompilationUnit, pkg: String, type: ClassOrInterfaceType, injectable: Map<String, String>): String? {
        val name = type.nameWithScope

        val fqn = resolveTypeName(cu, pkg, name) { candidate -> candidate in injectable } ?: return null
        val binary = injectable[fqn] ?: return null

        if (type.typeArguments.isPresent) error("$name: generic injected interfaces are not supported")

        return binary
    }

    private fun mixinTargets(cu: CompilationUnit, pkg: String, className: String, mixin: AnnotationExpr): List<String> {
        val args = when (mixin) {
            is NormalAnnotationExpr -> mixin.pairs.associate { it.nameAsString to it.value }
            is SingleMemberAnnotationExpr -> mapOf("value" to mixin.memberValue)
            else -> emptyMap()
        }

        fun list(expr: Expression?) = when (expr) {
            null -> emptyList()
            is ArrayInitializerExpr -> expr.values.toList()
            else -> listOf(expr)
        }

        val classes = list(args["value"]).map { expr ->
            if (expr !is ClassExpr) error("$className: expected a class literal in @Mixin, got '$expr'")

            val name = expr.type.asString()
            val fqn = resolveTypeName(cu, pkg, name) { false }
                ?: error("$className: could not resolve the @Mixin target '$name'; import it explicitly")

            // Nested targets need their binary name, assuming packages are lowercase and classes aren't
            val parts = fqn.split('.')
            val firstClass = parts.indexOfFirst { it.first().isUpperCase() }
            parts.subList(0, firstClass).plus(parts.subList(firstClass, parts.size).joinToString("$")).joinToString(".")
        }

        val strings = list(args["targets"]).map { expr ->
            (expr as? StringLiteralExpr)?.value?.replace('/', '.') ?: error("$className: expected a string literal in @Mixin targets, got '$expr'")
        }

        return classes + strings
    }

    /// Resolves a (possibly qualified) type name as written in [cu] to its FQN. Wildcard imports can only be resolved
    /// when [known] recognizes the candidate, otherwise the name is ambiguous and null is returned.
    private fun resolveTypeName(cu: CompilationUnit, pkg: String, name: String, known: (String) -> Boolean): String? {
        val outer = name.substringBefore('.')
        val rest = name.removePrefix(outer)

        // Already fully qualified
        if (outer.first().isLowerCase()) return name

        cu.imports.firstOrNull { !it.isAsterisk && !it.isStatic && it.name.identifier == outer }
            ?.let { return it.nameAsString + rest }

        cu.imports.filter { it.isAsterisk && !it.isStatic }
            .map { "${it.nameAsString}.$name" }
            .firstOrNull(known)
            ?.let { return it }

        val samePackage = qualify(pkg, name)
        if (known(samePackage)) return samePackage

        return if (cu.imports.any { it.isAsterisk && !it.isStatic }) null else samePackage
    }

    private fun qualify(pkg: String, name: String) = if (pkg.isEmpty()) name else "$pkg.$name"

    companion object {
        val MC_PREFIXES = listOf("net.minecraft.", "net.minecraftforge.", "cpw.mods.fml.")
    }
}

val generateInterfaceInjections = tasks.register<GenerateInterfaceInjections>("generateInterfaceInjections") {
    group = "build"
    description = "Generates the JST interface injection config from mixins that implement interfaces in src/injectedInterfaces"

    mixinSources.from(fileTree("src/main/java") { include("**/*.java") })
    interfaceSources.from(fileTree("src/injectedInterfaces/java") { include("**/*.java") })
    outputFile = layout.buildDirectory.file("generated/interfaceInjections/interfaces.json")
}

mcpTasks {
    interfaceInjectionConfigs.from(generateInterfaceInjections)
}

// Minecraft is recompiled with Java 8 against the injected interfaces, so they need to be Java 8 class files too
tasks.named<JavaCompile>("compileInjectedInterfacesJava") {
    val patchedMc = tasks.named<JavaCompile>("compilePatchedMcJava")
    javaCompiler = patchedMc.flatMap { it.javaCompiler }
    sourceCompatibility = "1.8"
    targetCompatibility = "1.8"
}

// RFG puts the injected interfaces on the classpath but doesn't package them, so they would be missing at runtime.
// shadowJar reads the source set outputs directly instead of the jar task's output, so it needs them too.
tasks.withType<Jar>().matching { it.name == "jar" || it.name == "shadowJar" }.configureEach {
    from(sourceSets["injectedInterfaces"].output)
}

tasks.named<Jar>("sourcesJar") {
    from(sourceSets["injectedInterfaces"].allSource)
}
