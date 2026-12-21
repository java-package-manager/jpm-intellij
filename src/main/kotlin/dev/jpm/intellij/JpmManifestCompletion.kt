package dev.jpm.intellij

import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.completion.PrioritizedLookupElement
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.json.psi.JsonArray
import com.intellij.json.psi.JsonStringLiteral
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileVisitor
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.ProcessingContext

/** What can be written in the lists of project.jsonc: packages for `exclude`, resource files for `filter`. */
object JpmSuggestions {
    /** A value to suggest, with the grey text next to it. */
    data class Suggestion(val value: String, val hint: String?)

    private const val MAX_FILES = 1000
    private val globCharacters = "*?[]{}\\".toSet()

    /**
     * The packages an exclusion can leave out: what [dependency] brings into the [modules], or, when it is null (the
     * manifest's own `exclude`), what all their runtime and dev dependencies bring in. Groups with several of these
     * packages follow as `group:*`.
     */
    fun exclusions(modules: List<JpmModuleInfo>, dependency: String?): List<Suggestion> {
        val found = java.util.TreeMap<String, String?>()
        for (m in modules) {
            val graph = m.graph.orEmpty()
            val roots = if (dependency != null) listOf(dependency) else m.dependencies.orEmpty().filter { it.scope != "test" }.map { it.key }
            val queue = ArrayDeque(roots.flatMap { graph[it]?.dependencies.orEmpty() })
            val seen = HashSet<String>()
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                if (!seen.add(id)) continue
                if (isMaven(id) && id != dependency) found.putIfAbsent(id, graph[id]?.version)
                queue.addAll(graph[id]?.dependencies.orEmpty())
            }
        }
        val groups = found.keys.groupingBy { it.substringBefore(':') }.eachCount().filterValues { it > 1 }
        return found.map { Suggestion(it.key, it.value) } + groups.map { Suggestion("${it.key}:*", "${it.value} packages") }
    }

    private fun isMaven(id: String) = id.count { it == ':' } == 1 && '/' !in id && !id.startsWith("workspace:")

    /** The text files below the resource folders [dirs], relative to them, as `filter` names them. */
    fun resources(dirs: List<VirtualFile>): List<Suggestion> {
        val out = sortedSetOf<String>()
        for (dir in dirs) {
            VfsUtilCore.visitChildrenRecursively(dir, object : VirtualFileVisitor<Unit>() {
                override fun visitFile(file: VirtualFile): Boolean {
                    com.intellij.openapi.progress.ProgressManager.checkCanceled()
                    if (out.size >= MAX_FILES) return false
                    if (file.isDirectory || file.fileType.isBinary) return true
                    VfsUtilCore.getRelativePath(file, dir)?.takeIf { path -> path.none { it in globCharacters } }?.let(out::add)
                    return true
                }
            })
        }
        return out.map { Suggestion(it, null) }
    }
}

/** Completes the items of `exclude` and `filter` in project.jsonc, leaving out those the list already has. */
class JpmManifestCompletion : CompletionContributor() {
    init {
        extend(CompletionType.BASIC, PlatformPatterns.psiElement().inside(JsonStringLiteral::class.java), object : CompletionProvider<CompletionParameters>() {
            override fun addCompletions(parameters: CompletionParameters, context: ProcessingContext, result: CompletionResultSet) {
                if (!JpmManifest.isManifest(parameters.originalFile)) return
                val literal = PsiTreeUtil.getParentOfType(parameters.position, JsonStringLiteral::class.java, false) ?: return
                val path = JpmManifest.path(literal)
                val suggestions = when {
                    JpmManifest.isExclusion(path) -> JpmSuggestions.exclusions(JpmManifest.jpmModules(literal), path[1].takeIf { path.size == 4 })
                    path == listOf("filter", "#") -> JpmSuggestions.resources(JpmManifest.resourceDirs(literal))
                    else -> return
                }
                val listed = (literal.parent as? JsonArray)?.valueList.orEmpty()
                    .filter { it != literal }.mapNotNull { (it as? JsonStringLiteral)?.value }.toSet()
                val start = literal.textRange.startOffset + 1
                val typed = parameters.editor.document.charsSequence.subSequence(start, maxOf(start, parameters.offset)).toString()
                val matching = result.withPrefixMatcher(typed)
                val open = suggestions.filter { it.value !in listed }
                open.forEachIndexed { i, s ->
                    val item = LookupElementBuilder.create(s.value).withTypeText(s.hint.orEmpty(), true)
                    matching.addElement(PrioritizedLookupElement.withPriority(item, (open.size - i).toDouble()))
                }
            }
        })
    }
}
