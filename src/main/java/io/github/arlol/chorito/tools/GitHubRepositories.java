package io.github.arlol.chorito.tools;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

public final class GitHubRepositories {

	private static final Pattern REMOTE = Pattern.compile(
			"https://github\\.com/([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+?)(?:\\.git)?/?"
	);

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private GitHubRepositories() {
	}

	/**
	 * The {@code owner/repo} a remote points at, or empty when it is not an
	 * https remote on github.com.
	 */
	public static Optional<String> nameOf(String remote) {
		Matcher matcher = REMOTE.matcher(remote);
		if (!matcher.matches()) {
			return Optional.empty();
		}
		return Optional.of(matcher.group(1));
	}

	public static Predicate<String> publicLookup() {
		return publicLookup(
				URI.create("https://api.github.com/"),
				token(System.getenv())
		);
	}

	/**
	 * {@code GH_TOKEN}, else {@code GITHUB_TOKEN}: what gh and GitHub Actions
	 * use.
	 */
	static Optional<String> token(Map<String, String> env) {
		return Stream.of("GH_TOKEN", "GITHUB_TOKEN")
				.map(env::get)
				.filter(value -> value != null && !value.isBlank())
				.findFirst();
	}

	/**
	 * Asks the GitHub API whether a repository is public, with {@code token}
	 * when there is one.
	 * <p>
	 * A 404 means private: GitHub gives it for a repository the caller cannot
	 * see. Any other failure -- the rate limit of 60 calls an hour without a
	 * token, a network error, an unreadable answer -- throws. Read as private,
	 * it would quietly drop the chores of a public repository; read as public,
	 * it would put an MIT licence on client code. {@code git ls-remote} cannot
	 * stand in for this: a credential helper signs it in and private
	 * repositories answer like public ones.
	 * <p>
	 * Each repository is asked about once. The predicate travels with every
	 * refreshed {@link ChoreContext}, so all chores of a run share the answer.
	 */
	public static Predicate<String> publicLookup(
			URI apiBase,
			Optional<String> token
	) {
		HttpClient client = HttpClient.newBuilder()
				.connectTimeout(TIMEOUT)
				.proxy(ProxySelector.getDefault())
				.followRedirects(HttpClient.Redirect.NORMAL)
				.build();
		Map<String, Boolean> answers = new ConcurrentHashMap<>();
		return name -> answers.computeIfAbsent(
				name,
				n -> isPublic(client, apiBase, token, n)
		);
	}

	private static boolean isPublic(
			HttpClient client,
			URI apiBase,
			Optional<String> token,
			String name
	) {
		HttpRequest.Builder request = HttpRequest
				.newBuilder(apiBase.resolve("repos/" + name))
				.timeout(TIMEOUT)
				.header("Accept", "application/vnd.github+json")
				.GET();
		token.ifPresent(t -> request.header("Authorization", "Bearer " + t));
		HttpResponse<String> response;
		try {
			response = client.send(
					request.build(),
					HttpResponse.BodyHandlers.ofString()
			);
		} catch (IOException e) {
			throw new UncheckedIOException(
					"Could not ask GitHub whether " + name + " is public",
					e
			);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		if (response.statusCode() == 404) {
			return false;
		}
		if (response.statusCode() != 200) {
			throw new IllegalStateException(
					"GitHub answered " + response.statusCode() + " for " + name
							+ ": " + response.body()
			);
		}
		JsonNode isPrivate;
		try {
			isPrivate = Jsons.objectMapper()
					.readTree(response.body())
					.path("private");
		} catch (JacksonException e) {
			throw new IllegalStateException(
					"GitHub's answer for " + name + " is not JSON",
					e
			);
		}
		if (!isPrivate.isBoolean()) {
			throw new IllegalStateException(
					"GitHub's answer for " + name + " has no private flag"
			);
		}
		return !isPrivate.booleanValue();
	}

}
