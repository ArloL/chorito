package io.github.arlol.chorito.chores;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.GitHubActionsWorkflowFile;
import io.github.arlol.chorito.tools.JavaVersions;
import io.github.arlol.chorito.tools.RandomCronBuilder;
import io.github.arlol.chorito.tools.Template;
import io.github.arlol.chorito.tools.WorkflowJobs;

public class CodeQlAnalysisChore implements Chore {

	@Override
	public ChoreContext doit(ChoreContext context) {
		// Code scanning is not available for private repositories, where the
		// workflow only fails.
		if (!context.isPublicGitHubRepository()) {
			return context;
		}

		List<String> languages = new ArrayList<>();

		if (context.textFiles()
				.stream()
				.anyMatch(path -> path.endsWith("pom.xml"))) {
			languages.add("java-kotlin");
		}
		if (context.textFiles()
				.stream()
				.anyMatch(path -> path.endsWith("package.json"))) {
			languages.add("javascript-typescript");
		}
		if (context.textFiles()
				.stream()
				.anyMatch(
						path -> path.endsWith("Pipfile")
								|| path.endsWith("pyproject.toml")
				)) {
			languages.add("python");
		}
		if (context.textFiles()
				.stream()
				.anyMatch(path -> path.endsWith("go.mod"))) {
			languages.add("go");
		}
		languages.add("actions");
		languages.sort(Comparator.naturalOrder());

		RandomCronBuilder randomCronBuilder = new RandomCronBuilder(
				context.randomGenerator()
		);
		var template = Template.codeQlAnalysisWorkflow();
		template.removeSetupMavenWrapperUnlessWrapped(context);
		template.setOnScheduleCron(randomCronBuilder.randomDayOfMonth());

		Path codeqlWorkflow = context
				.resolve(".github/workflows/codeql-analysis.yaml");
		String before = "";
		if (FilesSilent.exists(codeqlWorkflow)) {
			var workflowFile = new GitHubActionsWorkflowFile(
					FilesSilent.readString(codeqlWorkflow)
			);
			before = workflowFile.asStringWithoutVersions();
			template.setOn(workflowFile.getOn());
			template.setEnv(workflowFile.getEnv());
			// The env is the template's: it drops the JAVA_VERSION older
			// workflows set.
			template.addTopLevelKeysFrom(workflowFile, "env");
			template.keepNewerPinsFrom(workflowFile);
		}

		// After setOn, so it catches both the block just copied from the
		// repository and the template's own when there was nothing to copy.
		// Either can say main in a repository that is still on master, where
		// a branch filter matching nothing leaves the workflow never running.
		context.mainBranch().ifPresent(template::renameOnBranches);

		if (!languages.contains("java-kotlin")) {
			template.removeActionFromJob(
					WorkflowJobs.ANALYZE,
					"jdx/mise-action"
			);
			template.removeActionFromJob(WorkflowJobs.ANALYZE, "actions/cache");
			template.removeEnv();
		}

		// Only Autobuild finds a project outside the root or without a wrapper.
		if (!FilesSilent.exists(context.resolve("pom.xml"))
				|| !FilesSilent.exists(context.resolve("mvnw"))) {
			template.removeStepByName(WorkflowJobs.ANALYZE, "Build with Maven");
			template.removeStepCondition(WorkflowJobs.ANALYZE, "Autobuild");
		}

		if (!GitHubActionChore.linuxBuildSavesMavenCache(context)) {
			template.saveMavenCache(WorkflowJobs.ANALYZE);
		}

		// Only a repository with a native profile has anything to skip.
		if (!JavaVersions.buildsOnGraalVm(context)) {
			template.removeEnvFromMavenSteps(
					WorkflowJobs.ANALYZE,
					JavaVersions.SKIP_NATIVE_IMAGE_ENV
			);
		}

		template.setJobMatrixKey(WorkflowJobs.ANALYZE, "language", languages);

		if (!template.asStringWithoutVersions().equals(before)) {
			FilesSilent.writeString(codeqlWorkflow, template.asString());
		}

		return context;
	}

}
