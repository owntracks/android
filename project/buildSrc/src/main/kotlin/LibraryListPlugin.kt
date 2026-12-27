import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register

/**
 * Lists the libraries each variant is built with, as `group:name:version` lines in a
 * `libraries.txt` asset, so the About screen can credit all of them and stays in step with the
 * build.
 */
class LibraryListPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    val androidComponents =
        project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
    androidComponents.onVariants { variant ->
      val task =
          project.tasks.register<GenerateLibraryList>(
              "generate${variant.name.replaceFirstChar(Char::uppercase)}LibraryList",
          ) {
            modules.set(
                variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map(
                    ::externalModules,
                ),
            )
          }
      variant.sources.assets?.addGeneratedSourceDirectory(task, GenerateLibraryList::outputDir)
    }
  }

  /** Every external module in the graph under [root], as sorted `group:name:version`. */
  private fun externalModules(root: ResolvedComponentResult): List<String> {
    val seen = mutableSetOf<ResolvedComponentResult>()
    val pending = ArrayDeque(listOf(root))
    while (pending.isNotEmpty()) {
      val component = pending.removeFirst()
      if (seen.add(component)) {
        component.dependencies
            .filterIsInstance<ResolvedDependencyResult>()
            .forEach { pending.add(it.selected) }
      }
    }
    return seen
        .mapNotNull { it.id as? ModuleComponentIdentifier }
        .map { "${it.group}:${it.module}:${it.version}" }
        .distinct()
        .sorted()
  }
}

@CacheableTask
abstract class GenerateLibraryList : DefaultTask() {
  @get:Input abstract val modules: ListProperty<String>

  @get:OutputDirectory abstract val outputDir: DirectoryProperty

  @TaskAction
  fun generate() {
    outputDir.get().file("libraries.txt").asFile.writeText(modules.get().joinToString("\n"))
  }
}
