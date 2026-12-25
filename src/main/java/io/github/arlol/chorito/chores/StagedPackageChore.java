package io.github.arlol.chorito.chores;

import java.nio.file.Path;

import io.github.arlol.chorito.tools.ChoreContext;
import io.github.arlol.chorito.tools.FilesSilent;
import io.github.arlol.chorito.tools.GitHubActionsWorkflowFile;
import io.github.arlol.chorito.tools.JavaVersions;
import io.github.arlol.chorito.tools.MavenPomFile;
import io.github.arlol.chorito.tools.Template;
import io.github.arlol.chorito.tools.WorkflowJobs;

/**
 * Has {@code deploy} publish the package {@code linux} built instead of
 * building it again next to the {@code packages: write} token.
 */
public class StagedPackageChore implements Chore {

	@Override
	public ChoreContext doit(ChoreContext context) {
		Path pom = context.resolve("pom.xml");
		if (!FilesSilent.exists(pom)
				|| !MavenPomFile.read(pom).buildsJarWithSourcesAndJavadoc()) {
			return context;
		}
		boolean graal = JavaVersions.buildsOnGraalVm(context);
		GitHubActionsWorkflowFile.updateEach(context, workflow -> {
			var template = Template.mainWorkflow();
			if (!graal) {
				template.removeEnvFromMavenSteps(
						WorkflowJobs.DEPLOY,
						JavaVersions.SKIP_NATIVE_IMAGE_ENV
				);
			}
			template.keepNewerPinsFrom(workflow);
			workflow.publishStagedPackage(template);
		});
		return context;
	}

}
