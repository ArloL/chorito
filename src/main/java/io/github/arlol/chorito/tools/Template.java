package io.github.arlol.chorito.tools;

import java.util.Optional;
import java.util.Set;

import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;

/**
 * The workflows chorito ships to the repositories it manages.
 * <p>
 * {@code src/main/resources/io/github/arlol/chorito/github-settings} is a
 * symlink to chorito's own {@code .github}, so one set of files serves two
 * requirement sets: what chorito needs to build and release itself, and what an
 * arbitrary repository should be handed as a default. Keeping the symlink is
 * deliberate -- it guarantees every template is a workflow that actually runs
 * -- but it means an edit to chorito's own CI is an edit to the product.
 * <p>
 * This class is the one place that reads those resources, and
 * {@link #CHORITO_ONLY_PERMISSIONS}, {@link #CHORITO_ONLY_MAVEN_ENV} and
 * {@link #generalise} are the one place that says which parts of them are
 * chorito's alone. Before it, that knowledge lived as prose in two Javadoc
 * comments beside two hand-written corrections in two different chores, and
 * each one was written after someone noticed a leak that had already shipped.
 * Read a template through here and what comes back is already general; add to
 * the list below when chorito grants itself something new.
 */
public abstract class Template {

	private static final String WORKFLOWS = "github-settings/workflows/";
	private static final String MAVEN_SETTINGS = "github-settings/maven-settings.xml";
	private static final String MISE_ACTION = "jdx/mise-action";
	private static final String CACHE_ACTION = "actions/cache";
	private static final String SONAR_PLUGIN_STEP = "Add Sonar plugin to the Maven cache";
	private static final String ATTEST_STEP = "Attest the release assets";
	public static final String UPLOAD_SARIF_ACTION = "github/codeql-action/upload-sarif";
	private static final String ZIZMOR_SARIF_FORMAT = "--format sarif . > results.sarif";
	/**
	 * What uploading SARIF asks for: {@code security-events} to write the
	 * results, and {@code actions} to read the run in a private repository.
	 */
	private static final Set<String> CODE_SCANNING_PERMISSIONS = Set
			.of("security-events", "actions");

	/**
	 * Permissions chorito's own jobs hold that no repository gets by default.
	 * chorito attests its releases, so its release job mints an OIDC token and
	 * writes attestations; copying that across would hand those to every
	 * release job whether or not it publishes anything.
	 * <p>
	 * Taken from {@link WorkflowJobs#ATTESTATION_PERMISSIONS} rather than
	 * listed again, so what is stripped here and what
	 * {@code AttestReleaseAssetsChore} grants back cannot drift apart. That
	 * chore reads the step earning them through
	 * {@link #attestReleaseAssetsStep()}.
	 */
	private static final Set<String> CHORITO_ONLY_PERMISSIONS = WorkflowJobs.ATTESTATION_PERMISSIONS
			.keySet();

	/**
	 * The token chorito's builds pass to {@code NativeExecutableIT}, which asks
	 * the GitHub API. No other repository gets it, but one that passes it
	 * already, like chorito itself, keeps it when a platform job is replaced:
	 * see {@link GitHubActionsWorkflowFile#keepMavenEnvFrom}.
	 */
	public static final String CHORITO_ONLY_MAVEN_ENV = "GH_TOKEN";

	private Template() {
	}

	public static GitHubActionsWorkflowFile mainWorkflow() {
		return generalise(load("main.yaml"));
	}

	public static GitHubActionsWorkflowFile sonarcloudWorkflow() {
		return generalise(load("sonarcloud.yaml"));
	}

	public static GitHubActionsWorkflowFile choresWorkflow() {
		return generalise(load("chores.yaml"));
	}

	/**
	 * check-actions.yaml without what only suits chorito.
	 * <p>
	 * chorito's zizmor job uploads its findings to code scanning as SARIF. A
	 * private repository only has code scanning with GitHub Code Security, and
	 * without it the upload fails and turns the check red, so the template
	 * reports the findings as annotations on the run instead. A public
	 * repository always has code scanning and gets SARIF, and any repository
	 * that switches to it keeps it from then on: see {@link #zizmorSarifJob()}.
	 * <p>
	 * The debug job dumps every context on every run, which is chorito's habit
	 * and not something to hand to a repository that did not ask for it.
	 */
	public static GitHubActionsWorkflowFile checkActionsWorkflow() {
		var workflow = generalise(load("check-actions.yaml"));
		workflow.removeJob(WorkflowJobs.DEBUG);
		workflow.replaceInRun(
				WorkflowJobs.ZIZMOR,
				ZIZMOR_SARIF_FORMAT,
				"--format github ."
		);
		workflow.removeStepUsing(WorkflowJobs.ZIZMOR, UPLOAD_SARIF_ACTION);
		workflow.revokeJobPermissions(CODE_SCANNING_PERMISSIONS);
		return workflow;
	}

	/**
	 * The zizmor job as chorito runs it, uploading SARIF to code scanning. It
	 * is what a public repository gets, and what a check-actions workflow
	 * already uploading SARIF keeps.
	 */
	public static Optional<MappingNode> zizmorSarifJob() {
		return generalise(load("check-actions.yaml"))
				.getJob(WorkflowJobs.ZIZMOR);
	}

	public static GitHubActionsWorkflowFile checkRenovateWorkflow() {
		return generalise(load("check-renovate.yaml"));
	}

	public static GitHubActionsWorkflowFile checkDependabotWorkflow() {
		return generalise(load("check-dependabot.yaml"));
	}

	public static GitHubActionsWorkflowFile codeQlAnalysisWorkflow() {
		return generalise(load("codeql-analysis.yaml"));
	}

	/**
	 * The step chorito's own release job uses to attest its assets.
	 * <p>
	 * The one deliberate read of a chorito-specific element: the step is what
	 * {@code AttestReleaseAssetsChore} copies into a release job that publishes
	 * assets, together with the permissions {@link #generalise} takes off every
	 * other template. Empty when chorito stops attesting its own releases, at
	 * which point that chore has nothing to offer and steps aside.
	 */
	public static Optional<Node> attestReleaseAssetsStep() {
		return load("main.yaml")
				.getStepByName(WorkflowJobs.RELEASE, ATTEST_STEP);
	}

	/** The step that downloads the Maven wrapper distribution with retries. */
	public static Optional<Node> setupMavenWrapperStep() {
		return load("main.yaml").getStepUsing(
				WorkflowJobs.LINUX,
				GitHubActionsWorkflowFile.SETUP_MAVEN_WRAPPER
		);
	}

	/**
	 * The step that installs the JDK from {@code .tool-versions}, as chorito's
	 * own deploy job runs it.
	 */
	public static Optional<Node> miseStep() {
		return load("main.yaml").getStepUsing(WorkflowJobs.DEPLOY, MISE_ACTION);
	}

	/**
	 * The step that caches the Maven repository, as the linux build runs it.
	 * Not deploy's: a job publishing with {@code packages: write} restores no
	 * cache another job could have poisoned.
	 */
	public static Optional<Node> mavenCacheStep() {
		return mainWorkflow().getStepUsing(WorkflowJobs.LINUX, CACHE_ACTION);
	}

	/**
	 * The step that puts the Sonar plugin into the cache the linux build saves.
	 * Only a repository running Sonar gets it.
	 */
	public static Optional<Node> sonarPluginStep() {
		return load("main.yaml")
				.getStepByName(WorkflowJobs.LINUX, SONAR_PLUGIN_STEP);
	}

	/** The settings file chorito's own deploy job passes to Maven. */
	public static String mavenSettings() {
		return ClassPathFiles.readString(MAVEN_SETTINGS);
	}

	private static GitHubActionsWorkflowFile load(String workflow) {
		return new GitHubActionsWorkflowFile(
				ClassPathFiles.readString(WORKFLOWS + workflow)
		);
	}

	/**
	 * Takes off what belongs to chorito and leaves what belongs to everyone.
	 * <p>
	 * Add to this when chorito grants itself something new, and to
	 * {@code TemplateTest} so the next omission fails the build rather than
	 * shipping.
	 */
	private static GitHubActionsWorkflowFile generalise(
			GitHubActionsWorkflowFile workflow
	) {
		workflow.revokeJobPermissions(CHORITO_ONLY_PERMISSIONS);
		workflow.jobNames()
				.forEach(
						job -> workflow.removeEnvFromMavenSteps(
								job,
								CHORITO_ONLY_MAVEN_ENV
						)
				);
		workflow.removeStepByName(WorkflowJobs.LINUX, SONAR_PLUGIN_STEP);
		workflow.removeStepId(WorkflowJobs.LINUX, CACHE_ACTION);
		return workflow;
	}

}
