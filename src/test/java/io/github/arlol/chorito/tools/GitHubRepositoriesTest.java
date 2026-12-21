package io.github.arlol.chorito.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

public class GitHubRepositoriesTest {

	private HttpServer server;
	private final AtomicInteger requests = new AtomicInteger();
	private final AtomicReference<String> authorization = new AtomicReference<>();

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(
				new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
				0
		);
		server.createContext("/repos/", exchange -> {
			requests.incrementAndGet();
			authorization.set(
					exchange.getRequestHeaders().getFirst("Authorization")
			);
			String path = exchange.getRequestURI().getPath();
			int status = 200;
			String body = switch (path) {
			case "/repos/owner/public" -> "{\"private\":false}";
			case "/repos/owner/private" -> "{\"private\":true}";
			case "/repos/owner/garbled" -> "not json";
			case "/repos/owner/limited" -> {
				status = 403;
				yield "{\"message\":\"API rate limit exceeded\"}";
			}
			default -> {
				status = 404;
				yield "{\"message\":\"Not Found\"}";
			}
			};
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	private Predicate<String> lookup() {
		return lookup(Optional.empty());
	}

	private Predicate<String> lookup(Optional<String> token) {
		return GitHubRepositories.publicLookup(
				URI.create(
						"http://localhost:" + server.getAddress().getPort()
								+ "/"
				),
				token
		);
	}

	@Test
	void publicRepositoryIsPublic() {
		assertThat(lookup().test("owner/public")).isTrue();
	}

	@Test
	void privateRepositoryIsNotPublic() {
		assertThat(lookup().test("owner/private")).isFalse();
	}

	@Test
	void notFoundIsNotPublic() {
		assertThat(lookup().test("owner/missing")).isFalse();
	}

	/**
	 * Read as private, a rate limit would quietly drop the chores of every
	 * public repository after the sixtieth.
	 */
	@Test
	void rateLimitFails() {
		assertThatThrownBy(() -> lookup().test("owner/limited"))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("403")
				.hasMessageContaining("API rate limit exceeded");
	}

	@Test
	void unreadableAnswerFails() {
		assertThatThrownBy(() -> lookup().test("owner/garbled"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void unreachableApiFails() {
		Predicate<String> lookup = lookup();
		server.stop(0);

		assertThatThrownBy(() -> lookup.test("owner/public"))
				.isInstanceOf(UncheckedIOException.class);
	}

	@Test
	void sendsTheToken() {
		lookup(Optional.of("secret")).test("owner/public");

		assertThat(authorization).hasValue("Bearer secret");
	}

	@Test
	void sendsNoTokenWithoutOne() {
		lookup().test("owner/public");

		assertThat(authorization).hasNullValue();
	}

	@Test
	void tokenComesFromGhTokenThenGithubToken() {
		assertThat(
				GitHubRepositories.token(
						Map.of("GH_TOKEN", "gh", "GITHUB_TOKEN", "github")
				)
		).hasValue("gh");
		assertThat(GitHubRepositories.token(Map.of("GITHUB_TOKEN", "github")))
				.hasValue("github");
		assertThat(
				GitHubRepositories
						.token(Map.of("GH_TOKEN", " ", "GITHUB_TOKEN", ""))
		).isEmpty();
	}

	@Test
	void eachRepositoryIsAskedAboutOnce() {
		Predicate<String> lookup = lookup();

		lookup.test("owner/public");
		lookup.test("owner/public");

		assertThat(requests).hasValue(1);
	}

	@Test
	void nameOfGitHubRemotes() {
		assertThat(
				GitHubRepositories.nameOf("https://github.com/ArloL/chorito")
		).hasValue("ArloL/chorito");
		assertThat(
				GitHubRepositories
						.nameOf("https://github.com/ArloL/chorito.git")
		).hasValue("ArloL/chorito");
		assertThat(
				GitHubRepositories.nameOf("https://github.com/ArloL/chorito/")
		).hasValue("ArloL/chorito");
		assertThat(
				GitHubRepositories.nameOf("https://github.com/ArloL/chorito.js")
		).hasValue("ArloL/chorito.js");
	}

	@Test
	void nameOfOtherRemotes() {
		assertThat(
				GitHubRepositories.nameOf("https://gitlab.com/ArloL/chorito")
		).isEmpty();
		assertThat(
				GitHubRepositories.nameOf("git@github.com:ArloL/chorito.git")
		).isEmpty();
		assertThat(GitHubRepositories.nameOf("https://github.com/ArloL"))
				.isEmpty();
		assertThat(
				GitHubRepositories
						.nameOf("https://github.com/ArloL/chorito/tree/main")
		).isEmpty();
	}

}
