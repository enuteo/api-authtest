package bes.tcc.apiauthtest.service;

import bes.tcc.apiauthtest.dto.AuthenticationConfig;
import bes.tcc.apiauthtest.dto.AuthenticationUser;
import bes.tcc.apiauthtest.dto.Endpoint;
import bes.tcc.apiauthtest.dto.ObjectAccessConfig;
import bes.tcc.apiauthtest.dto.ObjectAccessRule;
import bes.tcc.apiauthtest.dto.ObjectInstance;
import bes.tcc.apiauthtest.dto.TokenResponse;
import bes.tcc.apiauthtest.util.RequestUtils;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class EndpointExecutionService {
	private static final DateTimeFormatter REPORT_TIMESTAMP =
			DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSSSSSSS'Z'").withZone(ZoneOffset.UTC);
	private static final DateTimeFormatter FAILURE_REPORT_TIMESTAMP =
			DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSS").withZone(ZoneId.systemDefault());

	private final AuthenticationService authenticationService;
	private final CallService callService;

	public EndpointExecutionService(AuthenticationService authenticationService, CallService callService) {
		this.authenticationService = authenticationService;
		this.callService = callService;
	}

	public Path execute(
			AuthenticationConfig config,
			List<Endpoint> endpoints,
			String baseUrl,
			Map<String, String> pathParameters,
			Path reportPath) throws IOException, InterruptedException {
		return execute(config, ObjectAccessConfig.empty(), endpoints, baseUrl, pathParameters, reportPath);
	}

	public ExecutionResult executeWithResult(
			AuthenticationConfig config,
			List<Endpoint> endpoints,
			String baseUrl,
			Map<String, String> pathParameters,
			Path reportPath) throws IOException, InterruptedException {
		return executeWithResult(
				config, ObjectAccessConfig.empty(), endpoints, baseUrl, pathParameters, reportPath);
	}

	/**
	 * Executa cada operação com cada usuário. Nas operações com objetos declarados na configuração
	 * de BOLA (objects.yaml), cada usuário chama cada objeto, e o relatório registra o dono e o acesso
	 * esperado conforme as permissões explícitas. Nas demais operações, usa os parâmetros padrão,
	 * como antes.
	 */
	public Path execute(
			AuthenticationConfig config,
			ObjectAccessConfig objectAccess,
			List<Endpoint> endpoints,
			String baseUrl,
			Map<String, String> pathParameters,
			Path reportPath) throws IOException, InterruptedException {
		return executeWithResult(config, objectAccess, endpoints, baseUrl, pathParameters, reportPath)
				.reportPath();
	}

	public ExecutionResult executeWithResult(
			AuthenticationConfig config,
			ObjectAccessConfig objectAccess,
			List<Endpoint> endpoints,
			String baseUrl,
			Map<String, String> pathParameters,
			Path reportPath) throws IOException, InterruptedException {
		Instant runInstant = Instant.now();
		StringBuilder report = new StringBuilder()
				.append("API Authtest execution report\n")
				.append("Generated: ")
				.append(OffsetDateTime.ofInstant(runInstant, ZoneId.systemDefault())).append('\n')
				.append("Base URL: ").append(baseUrl).append("\n\n");
		StringBuilder failures = new StringBuilder();
		Path generatedReport;

		try {
			for (AuthenticationUser user : config.users()) {
				report.append("User: ").append(user.username()).append('\n')
						.append("Roles: ").append(String.join(", ", user.roles())).append('\n');

				TokenResponse token;
				try {
					token = authenticationService.authenticate(config, user);
					report.append("Authentication: successful\n");
				} catch (AuthenticationFailureException exception) {
					report.append("Authentication: failed\n")
							.append("Error: ").append(exception.getMessage()).append("\n\n");
					appendAuthenticationFailure(failures, user, config, exception);
					continue;
				}

				for (Endpoint endpoint : endpoints) {
					Optional<ObjectAccessRule> rule = objectAccess.ruleFor(endpoint);
					if (rule.isEmpty()) {
						List<Map<String, String>> userPathParameters =
								pathParametersForUser(endpoint, pathParameters, user.objects());
						if (userPathParameters.isEmpty()) {
							appendEndpoint(report, endpoint);
							report.append("Objects: ").append(user.objects()).append('\n')
									.append("Request: skipped; no objects configured\n");
						}
						for (Map<String, String> requestPathParameters : userPathParameters) {
							callAuthenticated(report, user, token, endpoint, baseUrl,
									requestPathParameters, null, null, failures);
						}
						continue;
					}
					for (ObjectInstance object : rule.get().objects()) {
						callAuthenticated(report, user, token, endpoint, baseUrl,
								object.pathParameters(), object.queryParameters(), object, failures);
					}
				}
				report.append('\n');
			}

			report.append("User: (unauthenticated)\n")
					.append("Roles: none\n")
					.append("Authentication: not attempted; no bearer token sent\n");
			for (Endpoint endpoint : endpoints) {
				Optional<ObjectAccessRule> rule = objectAccess.ruleFor(endpoint);
				if (rule.isEmpty()) {
					callUnauthenticated(report, endpoint, baseUrl, pathParameters, null, null, failures);
					continue;
				}
				for (ObjectInstance object : rule.get().objects()) {
					callUnauthenticated(report, endpoint, baseUrl,
							object.pathParameters(), object.queryParameters(), object, failures);
				}
			}
		} finally {
			generatedReport = writeReport(reportPath, runInstant, report.toString());
		}
		Optional<Path> failureReportPath = failures.isEmpty()
				? Optional.empty()
				: Optional.of(writeFailureReport(reportPath, runInstant, failures.toString()));
		return new ExecutionResult(generatedReport, failureReportPath, !failures.isEmpty());
	}

	private void callAuthenticated(
			StringBuilder report,
			AuthenticationUser user,
			TokenResponse token,
			Endpoint endpoint,
			String baseUrl,
			Map<String, String> pathParameters,
			Map<String, String> queryParameters,
			ObjectInstance object,
			StringBuilder failures) throws IOException, InterruptedException {
		appendEndpoint(report, endpoint);
		if (object == null && RequestUtils.PATH_PARAMETER.matcher(endpoint.getUrl()).find()) {
			report.append("Objects: ").append(user.objects()).append('\n');
		}
		String expected = null;
		if (object != null) {
			expected = expectedAccess(object, user.username(), requiredFunction(endpoint));
			appendObject(report, object, expected);
		}
		int expectedStatus = expectedHttpStatus(endpoint, user, object);
		report.append("Expected HTTP status: ").append(expectedStatus);
		if (expectedStatus != 200) {
			report.append(" (").append(expectedStatusMessage(expectedStatus)).append(')');
		}
		report.append('\n');
		try {
			HttpCallResult result = callService.call(
					endpoint,
					baseUrl,
					pathParameters,
					queryParameters,
					null,
					null,
					token.accessToken());
			HttpResponse<String> response = result.response();
			appendResponse(report, response, true);
			appendIfFailure(failures, user.username(), endpoint, expectedStatus, result);
			System.out.printf("User %s (%s) -> %s %s: HTTP %d%s%n",
					user.username(), String.join(",", user.roles()), endpoint.getMethod(),
					endpoint.getUrl(), response.statusCode(), consoleObjectSuffix(object, expected));
		} catch (IOException | IllegalArgumentException exception) {
			report.append("Request: failed\n")
					.append("Error: ").append(exception.getMessage()).append('\n');
			throw exception;
		}
	}

	private void callUnauthenticated(
			StringBuilder report,
			Endpoint endpoint,
			String baseUrl,
			Map<String, String> pathParameters,
			Map<String, String> queryParameters,
			ObjectInstance object,
			StringBuilder failures) throws IOException, InterruptedException {
		appendEndpoint(report, endpoint);
		String expected = null;
		if (object != null) {
			expected = "DENIED (no credentials)";
			appendObject(report, object, expected);
		}
		report.append("Expected HTTP status: 407 (não há autenticação)\n");
		try {
			HttpCallResult result = callService.callWithoutAuthentication(
					endpoint, baseUrl, pathParameters, queryParameters, null, null);
			HttpResponse<String> response = result.response();
			appendResponse(report, response, false);
			appendIfFailure(failures, "(unauthenticated)", endpoint, 407, result);
			System.out.printf("User unauthenticated (no roles) -> %s %s: HTTP %d%s%n",
					endpoint.getMethod(), endpoint.getUrl(), response.statusCode(),
					consoleObjectSuffix(object, expected));
		} catch (IOException | IllegalArgumentException exception) {
			report.append("Request: failed\n")
					.append("Error: ").append(exception.getMessage()).append('\n');
			throw exception;
		}
	}

	private String expectedAccess(ObjectInstance object, String username, String function) {
		return object.hasPermission(username, function)
				? "ALLOWED (" + function + " permission)"
				: "DENIED (no " + function + " permission)";
	}

	private int expectedHttpStatus(Endpoint endpoint, AuthenticationUser user, ObjectInstance object) {
		if (!user.roles().containsAll(endpoint.getRequiredRoles())) {
			return 401;
		}
		if (object != null && !object.hasPermission(user.username(), requiredFunction(endpoint))) {
			return 403;
		}
		return 200;
	}

	private String requiredFunction(Endpoint endpoint) {
		return switch (endpoint.getMethod().toUpperCase(Locale.ROOT)) {
			case "GET", "HEAD" -> "READ";
			case "POST" -> "CREATE";
			case "PUT", "PATCH" -> "UPDATE";
			case "DELETE" -> "DELETE";
			default -> throw new IllegalArgumentException(
					"Cannot map HTTP method '" + endpoint.getMethod() + "' to a resource permission.");
		};
	}

	private String expectedStatusMessage(int status) {
		return switch (status) {
			case 401 -> "não autorizado a funcionalidade";
			case 403 -> "não tem permissão de acessar o recurso";
			case 407 -> "não há autenticação";
			default -> throw new IllegalArgumentException("Unexpected expected HTTP status: " + status);
		};
	}

	private void appendEndpoint(StringBuilder report, Endpoint endpoint) {
		report.append("\nEndpoint: ").append(endpoint.getMethod()).append(' ')
				.append(endpoint.getUrl()).append('\n');
	}

	private void appendObject(StringBuilder report, ObjectInstance object, String expected) {
		List<String> permissions = object.permissions().stream()
				.map(permission -> permission.username() + ":" + permission.function())
				.toList();
		report.append("Object: ").append(object.label())
				.append(" (permissions: ").append(String.join(", ", permissions)).append(")\n")
				.append("Expected access: ").append(expected).append('\n');
	}

	private void appendResponse(StringBuilder report, HttpResponse<String> response, boolean redactAuthorization) {
		report.append("Request URL: ").append(response.uri()).append('\n')
				.append("HTTP version: ").append(response.version()).append('\n')
				.append("HTTP status: ").append(response.statusCode()).append('\n')
				.append("Response headers:\n");
		response.headers().map().forEach((name, values) -> {
			report.append("  ").append(name).append(": ");
			if (name.equalsIgnoreCase("set-cookie")
					|| (redactAuthorization && name.equalsIgnoreCase("authorization"))) {
				report.append("[redacted]\n");
			} else {
				report.append(String.join(", ", values)).append('\n');
			}
		});
		report.append("Response body:\n")
				.append(response.body() == null || response.body().isEmpty()
						? "(empty)\n"
						: response.body() + "\n");
	}

	private void appendIfFailure(
			StringBuilder failures,
			String username,
			Endpoint endpoint,
			int expectedStatus,
			HttpCallResult result) {
		HttpResponse<String> response = result.response();
		int actualStatus = response.statusCode();
		boolean expectedSuccess = expectedStatus == 200;
		boolean actualSuccess = actualStatus >= 200 && actualStatus < 300;
		boolean failed = actualStatus >= 500
				|| (expectedSuccess && actualStatus >= 400 && actualStatus < 500)
				|| (!expectedSuccess && actualSuccess);
		if (!failed) {
			return;
		}

		String failureReason = actualStatus >= 500
				? "server error (5xx)"
				: expectedSuccess ? "expected 2xx but received 4xx" : "expected denial but received 2xx";
		failures.append("User: ").append(username).append('\n')
				.append("Endpoint: ").append(endpoint.getMethod()).append(' ')
				.append(endpoint.getUrl()).append('\n')
				.append("Expected HTTP status: ").append(expectedStatus).append('\n')
				.append("Actual HTTP status: ").append(actualStatus).append('\n')
				.append("Failure: ").append(failureReason).append('\n')
				.append("Request URL: ").append(response.uri()).append('\n')
				.append("Request headers:\n");
		appendHeaders(failures, response.request().headers().map());
		failures.append("Request body:\n")
				.append(result.requestBody() == null || result.requestBody().isEmpty()
						? "(empty)\n"
						: result.requestBody() + "\n")
				.append("Response headers:\n");
		appendHeaders(failures, response.headers().map());
		failures.append("Response body:\n")
				.append(response.body() == null || response.body().isEmpty()
						? "(empty)\n\n"
						: response.body() + "\n\n");
	}

	private void appendAuthenticationFailure(
			StringBuilder failures,
			AuthenticationUser user,
			AuthenticationConfig config,
			AuthenticationFailureException exception) {
		String requestUrl = exception.requestUrl() == null ? config.url() : exception.requestUrl();
		failures.append("User: ").append(user.username()).append('\n')
				.append("Endpoint: POST ").append(requestUrl).append('\n')
				.append("Authentication: failed\n")
				.append("Error: ").append(exception.getMessage()).append('\n');
		if (exception.responseStatus() != null) {
			failures.append("HTTP status: ").append(exception.responseStatus()).append('\n');
		}
		failures.append("Request URL: ").append(requestUrl).append('\n')
				.append("Request headers:\n");
		appendHeaders(failures, exception.requestHeaders());
		failures.append("Request body:\n")
				.append(exception.requestBody() == null || exception.requestBody().isEmpty()
						? "(empty)\n"
						: exception.requestBody() + "\n")
				.append("Response headers:\n");
		appendHeaders(failures, exception.responseHeaders());
		failures.append("Response body:\n")
				.append(exception.responseBody() == null || exception.responseBody().isEmpty()
						? "(empty)\n\n"
						: exception.responseBody() + "\n\n");
	}

	private void appendHeaders(StringBuilder destination, Map<String, List<String>> headers) {
		if (headers.isEmpty()) {
			destination.append("  (none)\n");
			return;
		}
		headers.forEach((name, values) -> destination.append("  ")
				.append(name).append(": ").append(String.join(", ", values)).append('\n'));
	}

	private List<Map<String, String>> pathParametersForUser(
			Endpoint endpoint, Map<String, String> defaults, List<String> objectValues) {
		var matcher = RequestUtils.PATH_PARAMETER.matcher(endpoint.getUrl());
		if (!matcher.find()) {
			return List.of(defaults);
		}
		String parameterName = matcher.group(1);
		if (matcher.find()) {
			return List.of(defaults);
		}
		List<Map<String, String>> parameters = new ArrayList<>();
		for (String objectValue : objectValues) {
			Map<String, String> values = new HashMap<>(defaults);
			values.put(parameterName, objectValue);
			parameters.add(Map.copyOf(values));
		}
		return parameters;
	}

	private String consoleObjectSuffix(ObjectInstance object, String expected) {
		return object == null ? "" : " [object " + object.label() + ", expected " + expected + "]";
	}
	private Path writeReport(Path configuredPath, Instant runInstant, String content) throws IOException {
		Path absolutePath = configuredPath.toAbsolutePath();
		Path parent = absolutePath.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}

		for (int collision = 0; ; collision++) {
			Path candidate = timestampedPath(absolutePath, runInstant, collision);
			try {
				Files.writeString(candidate, content, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
				return candidate;
			} catch (FileAlreadyExistsException exception) {
				// Add a suffix if two executions happen to share the same timestamp.
			}
		}
	}

	private Path writeFailureReport(Path configuredPath, Instant runInstant, String content) throws IOException {
		Path absolutePath = configuredPath.toAbsolutePath();
		Path parent = absolutePath.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}

		for (int collision = 0; ; collision++) {
			String fileName = "authtest-fails-"
					+ FAILURE_REPORT_TIMESTAMP.format(runInstant.plusMillis(collision)) + ".txt";
			Path candidate = absolutePath.resolveSibling(fileName);
			try {
				Files.writeString(candidate, content, StandardCharsets.UTF_8,
						StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
				return candidate;
			} catch (FileAlreadyExistsException exception) {
				// Advance the timestamp by one millisecond if another run used the same name.
			}
		}
	}

	private Path timestampedPath(Path configuredPath, Instant runInstant, int collision) {
		String fileName = configuredPath.getFileName().toString();
		int extensionStart = fileName.lastIndexOf('.');
		String name = extensionStart > 0 ? fileName.substring(0, extensionStart) : fileName;
		String extension = extensionStart > 0 ? fileName.substring(extensionStart) : "";
		String suffix = collision == 0 ? "" : "-" + collision;
		String timestampedName = name + "-" + REPORT_TIMESTAMP.format(runInstant) + suffix + extension;
		return configuredPath.resolveSibling(timestampedName);
	}
}
