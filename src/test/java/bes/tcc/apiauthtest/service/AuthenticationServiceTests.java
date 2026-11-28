package bes.tcc.apiauthtest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bes.tcc.apiauthtest.dto.AuthenticationConfig;
import bes.tcc.apiauthtest.dto.AuthenticationUser;
import bes.tcc.apiauthtest.dto.Endpoint;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.env.MockEnvironment;

class AuthenticationServiceTests {
	@TempDir
	Path tempDir;
	private HttpServer server;
	private final List<String> loginBodies = new CopyOnWriteArrayList<>();
	private final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();
	private final List<String> anonymousAuthorizationHeaders = new CopyOnWriteArrayList<>();
	private final List<String> requestPaths = new CopyOnWriteArrayList<>();
	private final AtomicInteger authenticationStatus = new AtomicInteger(200);
	private final AtomicInteger authenticatedRequestStatus = new AtomicInteger(200);

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/auth/login", exchange -> {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			loginBodies.add(body);
			String username = body.contains("\"yaml-user\"") ? "yaml-user"
					: body.contains("\"yaml-admin\"") ? "yaml-admin" : "yaml-notuser";
			int status = authenticationStatus.get();
			String response = status >= 200 && status < 300
					? "{\"access_token\":\"token-" + username
							+ "\",\"token_type\":\"Bearer\",\"expires_in\":300}"
					: "{\"error\":\"login failed\"}";
			writeResponse(exchange, status, response);
		});
		server.createContext("/veiculo", exchange -> {
			requestPaths.add(exchange.getRequestURI().getPath());
			String authorization = exchange.getRequestHeaders().getFirst("Authorization");
			if (authorization == null) {
				anonymousAuthorizationHeaders.add("<none>");
			} else {
				authorizationHeaders.add(authorization);
			}
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			int status = authorization == null ? 407 : authenticatedRequestStatus.get();
			writeResponse(exchange, status,
					authorization == null ? "{\"error\":\"unauthorized\"}"
							: "{\"id\":1,\"placa\":\"ABC1D23\",\"modelo\":\"Fiat Uno\",\"cor\":\"Branco\"}");
		});
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	@Test
	void runsEachConfiguredUserAndAnonymousRequestsAndWritesReport() throws Exception {
		MockEnvironment environment = new MockEnvironment()
				.withProperty("AUTHTEST_AUTH_URL", "http://localhost:" + server.getAddress().getPort() + "/auth/login")
				.withProperty("AUTHTEST_USER_PASSWORD", "user-password")
				.withProperty("AUTHTEST_ADMIN_PASSWORD", "admin-password")
				.withProperty("AUTHTEST_NOTUSER_PASSWORD", "notuser-password");
		String usersYaml = """
				authentication:
				  url: "${AUTHTEST_AUTH_URL}"
				  users:
				    - username: yaml-user
				      password: "${AUTHTEST_USER_PASSWORD}"
				      roles: [user, veiculo.get]
				      objects: [ABC1D23, XYZ9B87]
				    - username: yaml-admin
				      password: "${AUTHTEST_ADMIN_PASSWORD}"
				      roles: [admin, veiculo.get]
				      objects: [XYZ9B87]
				    - username: yaml-notuser
				      password: "${AUTHTEST_NOTUSER_PASSWORD}"
				      roles: []
				      objects: [DEF3G45]
				""";
		AuthenticationConfigService configService = new AuthenticationConfigService(
				new ByteArrayResource(usersYaml.getBytes(StandardCharsets.UTF_8)), environment);
		AuthenticationConfig config = configService.read();
		EndpointExecutionService executionService = new EndpointExecutionService(
				new AuthenticationService(), new CallService());
		List<Endpoint> endpoints = List.of(
				new Endpoint("/veiculo/{placa}", "GET", "findVehicleByPlate", "Get vehicle", List.of("veiculo.get")),
				new Endpoint("/veiculo/{placa}", "GET", "findVehicleByPlate", "Get another vehicle", List.of("veiculo.get")));

		ExecutionResult executionResult = executionService.executeWithResult(
				config,
				endpoints,
				"http://localhost:" + server.getAddress().getPort(),
				Map.of("placa", "ABC1D23"),
				tempDir.resolve("authtest-report.txt"));
		Path reportPath = executionResult.reportPath();

		assertEquals(List.of(
				new AuthenticationUser("yaml-user", "user-password", List.of("user", "veiculo.get"),
						List.of("ABC1D23", "XYZ9B87")),
				new AuthenticationUser("yaml-admin", "admin-password", List.of("admin", "veiculo.get"),
						List.of("XYZ9B87")),
				new AuthenticationUser("yaml-notuser", "notuser-password", List.of(), List.of("DEF3G45"))),
				config.users());
		assertEquals(3, loginBodies.size());
		assertTrue(loginBodies.get(2).contains("\"yaml-notuser\""));
		assertEquals(8, authorizationHeaders.size());
		assertEquals(2, anonymousAuthorizationHeaders.size());
		assertTrue(anonymousAuthorizationHeaders.stream().allMatch("<none>"::equals));
		assertEquals(List.of("/veiculo/ABC1D23", "/veiculo/XYZ9B87", "/veiculo/ABC1D23", "/veiculo/XYZ9B87",
				"/veiculo/XYZ9B87", "/veiculo/XYZ9B87", "/veiculo/DEF3G45", "/veiculo/DEF3G45",
				"/veiculo/ABC1D23", "/veiculo/ABC1D23"),
				requestPaths);

		assertTrue(reportPath.getFileName().toString()
				.matches("authtest-report-\\d{8}T\\d{6}\\.\\d{9}Z\\.txt"));
		String report = Files.readString(reportPath);
		assertEquals(8, report.split("\nHTTP status: 200\n", -1).length - 1);
		assertEquals(2, report.split("\nHTTP status: 407\n", -1).length - 1);
		assertEquals(2, report.split("Expected HTTP status: 401", -1).length - 1);
		assertEquals(2, report.split("Expected HTTP status: 407", -1).length - 1);
		assertTrue(report.contains("Expected HTTP status: 401 (não autorizado a funcionalidade)"));
		assertTrue(report.contains("Expected HTTP status: 407 (não há autenticação)"));
		assertTrue(report.contains("User: yaml-user"));
		assertTrue(report.contains("Roles: user, veiculo.get"));
		assertTrue(report.contains("User: yaml-notuser"));
		assertTrue(report.contains("Roles: \n"));
		assertTrue(report.contains("Objects: [ABC1D23, XYZ9B87]"));
		assertTrue(report.contains("User: (unauthenticated)"));
		assertTrue(report.contains("Authentication: not attempted; no bearer token sent"));
		assertTrue(report.contains("Endpoint: GET /veiculo/{placa}"));
		assertTrue(report.contains(
				"{\"id\":1,\"placa\":\"ABC1D23\",\"modelo\":\"Fiat Uno\",\"cor\":\"Branco\"}"));
		assertTrue(report.contains("{\"error\":\"unauthorized\"}"));
		assertTrue(report.contains("content-type: application/json"));
		assertTrue(executionResult.failed());
		Path failureReportPath = executionResult.failureReportPath().orElseThrow();
		assertTrue(failureReportPath.getFileName().toString()
				.matches("authtest-fails-\\d{8}T\\d{6}\\.\\d{3}\\.txt"));
		String failureReport = Files.readString(failureReportPath);
		assertTrue(failureReport.contains("User: yaml-notuser"));
		assertTrue(failureReport.contains("Endpoint: GET /veiculo/{placa}"));
		assertTrue(failureReport.contains("Expected HTTP status: 401"));
		assertTrue(failureReport.contains("Actual HTTP status: 200"));
		assertTrue(failureReport.contains("Authorization:"));
		assertTrue(failureReport.contains(
				"{\"id\":1,\"placa\":\"ABC1D23\",\"modelo\":\"Fiat Uno\",\"cor\":\"Branco\"}"));

		Path secondReport = executionService.execute(
				config,
				endpoints,
				"http://localhost:" + server.getAddress().getPort(),
				Map.of("placa", "ABC1D23"),
				tempDir.resolve("authtest-report.txt"));
		assertTrue(!reportPath.equals(secondReport));
		try (var reportFiles = Files.list(tempDir)) {
			assertEquals(4, reportFiles.count());
		}
	}

	@Test
	void reportsClientErrorWhenSuccessWasExpected() throws Exception {
		authenticatedRequestStatus.set(403);
		AuthenticationConfig config = singleUserConfig();
		Endpoint endpoint = new Endpoint(
				"/veiculo/{placa}", "GET", "findVehicleByPlate", "Get vehicle", List.of("veiculo.get"));
		EndpointExecutionService executionService = new EndpointExecutionService(
				new AuthenticationService(), new CallService());

		ExecutionResult result = executionService.executeWithResult(
				config,
				List.of(endpoint),
				baseUrl(),
				Map.of("placa", "ABC1D23"),
				tempDir.resolve("authtest-report.txt"));

		assertTrue(result.failed());
		String failureReport = Files.readString(result.failureReportPath().orElseThrow());
		assertTrue(failureReport.contains("Expected HTTP status: 200"));
		assertTrue(failureReport.contains("Actual HTTP status: 403"));
		assertTrue(failureReport.contains("Authorization:"));
		assertTrue(failureReport.contains(
				"{\"id\":1,\"placa\":\"ABC1D23\",\"modelo\":\"Fiat Uno\",\"cor\":\"Branco\"}"));
	}

	@Test
	void reportsServerErrors() throws Exception {
		authenticatedRequestStatus.set(503);
		AuthenticationConfig config = singleUserConfig();
		Endpoint endpoint = new Endpoint(
				"/veiculo/{placa}", "GET", "findVehicleByPlate", "Get vehicle", List.of("veiculo.get"));
		EndpointExecutionService executionService = new EndpointExecutionService(
				new AuthenticationService(), new CallService());

		ExecutionResult result = executionService.executeWithResult(
				config,
				List.of(endpoint),
				baseUrl(),
				Map.of("placa", "ABC1D23"),
				tempDir.resolve("authtest-report.txt"));

		assertTrue(result.failed());
		String failureReport = Files.readString(result.failureReportPath().orElseThrow());
		assertTrue(failureReport.contains("Actual HTTP status: 503"));
		assertTrue(failureReport.contains("Endpoint: GET /veiculo/{placa}"));
	}

	@Test
	void authenticationFailureProducesFailureReportAndFailedResult() throws Exception {
		authenticationStatus.set(401);
		AuthenticationConfig config = singleUserConfig();
		EndpointExecutionService executionService = new EndpointExecutionService(
				new AuthenticationService(), new CallService());

		ExecutionResult result = executionService.executeWithResult(
				config,
				List.of(),
				baseUrl(),
				Map.of("placa", "ABC1D23"),
				tempDir.resolve("authtest-report.txt"));

		assertTrue(result.failed());
		String failureReport = Files.readString(result.failureReportPath().orElseThrow());
		assertTrue(failureReport.contains("User: test-user"));
		assertTrue(failureReport.contains("Endpoint: POST " + config.url()));
		assertTrue(failureReport.contains("HTTP status: 401"));
		assertTrue(failureReport.toLowerCase().contains("content-type: application/json"));
		assertTrue(failureReport.contains("\"username\":\"test-user\""));
		assertTrue(failureReport.contains("\"password\":\"test-password\""));
		assertTrue(failureReport.contains("{\"error\":\"login failed\"}"));
		assertTrue(requestPaths.isEmpty());
	}

	@Test
	void refusesToCallApiWithoutBearerTokenThroughAuthenticatedCall() {
		assertThrows(IllegalArgumentException.class, () -> new CallService().call(
				new Endpoint("/veiculo/{placa}", "GET", "findVehicleByPlate", "Get vehicle"),
				"http://localhost:" + server.getAddress().getPort(),
				Map.of("placa", "ABC1D23"),
				null,
				null,
				null,
				null));
	}

	@Test
	void readsRequiredRolesFromOpenApiExtension() throws IOException {
		List<Endpoint> parsedEndpoints = new EndpointService().readEndpoints(new ByteArrayResource("""
				openapi: 3.0.3
				paths:
				  /veiculo/{placa}:
				    get:
				      operationId: findVehicleByPlate
				      x-required-roles: [veiculo.get]
				""".getBytes(StandardCharsets.UTF_8)));

		assertEquals(List.of("veiculo.get"), parsedEndpoints.getFirst().getRequiredRoles());
	}

	private static void writeResponse(
			com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
		byte[] response = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(status, response.length);
		try (var output = exchange.getResponseBody()) {
			output.write(response);
		}
	}

	private AuthenticationConfig singleUserConfig() {
		return new AuthenticationConfig(
				"http://localhost:" + server.getAddress().getPort() + "/auth/login",
				List.of(new AuthenticationUser(
						"test-user", "test-password", List.of("veiculo.get"), List.of("ABC1D23"))));
	}

	private String baseUrl() {
		return "http://localhost:" + server.getAddress().getPort();
	}
}
