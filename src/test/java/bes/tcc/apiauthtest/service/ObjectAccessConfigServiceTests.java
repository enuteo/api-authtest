package bes.tcc.apiauthtest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bes.tcc.apiauthtest.dto.AuthenticationConfig;
import bes.tcc.apiauthtest.dto.AuthenticationUser;
import bes.tcc.apiauthtest.dto.Endpoint;
import bes.tcc.apiauthtest.dto.ObjectAccessConfig;
import bes.tcc.apiauthtest.dto.ObjectAccessRule;
import bes.tcc.apiauthtest.dto.ObjectInstance;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

class ObjectAccessConfigServiceTests {
	@TempDir
	Path tempDir;

	private final AuthenticationConfig authentication = new AuthenticationConfig(
			"http://localhost/auth/login",
			List.of(
					new AuthenticationUser("user", "p1", List.of("user", "veiculo.get")),
					new AuthenticationUser("admin", "p2", List.of("admin", "veiculo.get")),
					new AuthenticationUser("notuser", "p3", List.of())));

	private final List<Endpoint> endpoints = List.of(
			new Endpoint("/veiculo/{placa}", "GET", "findVehicleByPlate", "Get vehicle", List.of("veiculo.get")),
			new Endpoint("/report", "GET", "getReport", "Get report"));

	@Test
	void packagedVehicleUsersAndPermissionsMatchTheConfiguredScenario() throws IOException {
		AuthenticationConfig configuredUsers = new AuthenticationConfigService(
				new ClassPathResource("users.yaml"), new MockEnvironment()).read();
		Endpoint vehicleEndpoint = endpoints.getFirst();
		ObjectAccessConfig configuredObjects = new ObjectAccessConfigService(
				new ClassPathResource("objects.yaml"), new MockEnvironment())
				.read(configuredUsers, List.of(vehicleEndpoint));

		assertEquals(List.of("ana", "bernardo", "clarice", "davi", "ester", "gabriel"),
				configuredUsers.users().stream().map(AuthenticationUser::username).toList());
		Map<String, Set<String>> expectedAccess = Map.of(
				"ABC1D23", Set.of("ana", "clarice"),
				"XYZ9B87", Set.of("ana", "clarice"),
				"DEF3G45", Set.of("ana", "clarice"),
				"JKL7M89", Set.of("clarice", "davi", "gabriel"),
				"PQR2S34", Set.of("clarice", "davi"),
				"TUV5W67", Set.of("clarice", "ester"),
				"HJK8L90", Set.of("clarice", "ester"));
		ObjectAccessRule vehicleRule = configuredObjects.ruleFor(vehicleEndpoint).orElseThrow();
		assertEquals(expectedAccess.size(), vehicleRule.objects().size());
		assertEquals(expectedAccess.keySet(),
				vehicleRule.objects().stream().map(vehicle -> vehicle.pathParameters().get("placa"))
						.collect(java.util.stream.Collectors.toSet()));

		for (ObjectInstance vehicle : vehicleRule.objects()) {
			String plate = vehicle.pathParameters().get("placa");
			Set<String> permittedUsers = expectedAccess.get(plate);
			assertTrue(permittedUsers != null, "Unexpected vehicle plate: " + plate);
			for (AuthenticationUser user : configuredUsers.users()) {
				assertEquals(permittedUsers.contains(user.username()), vehicle.hasPermission(user.username(), "READ"),
						"Unexpected READ permission for " + user.username() + " on " + plate);
			}
		}
	}

	private ObjectAccessConfig read(String yaml) throws IOException {
		return read(yaml, new MockEnvironment());
	}

	private ObjectAccessConfig read(String yaml, MockEnvironment environment) throws IOException {
		return new ObjectAccessConfigService(
				new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8)), environment)
				.read(authentication, endpoints);
	}

	@Test
	void readsExplicitPermissionsAndParameters() throws IOException {
		ObjectAccessConfig config = read("""
				objects:
				  - operation: get /veiculo/{placa}
				    instances:
				      - id: obj-user
				        permissions:
				          - user: "${OWNER:user}"
				            function: read
				          - user: admin
				            function: UPDATE
				        pathParameters:
				          placa: ABC1D23
				      - permissions:
				          - user: admin
				            function: READ
				        pathParameters:
				          placa: XYZ9B87
				  - operation: GET /report
				    instances:
				      - permissions:
				          - user: admin
				            function: READ
				        queryParameters:
				          report_id: 7
				""");

		ObjectAccessRule objectRule = config.ruleFor(endpoints.get(0)).orElseThrow();
		assertEquals("GET /veiculo/{placa}", objectRule.operation());
		assertEquals(2, objectRule.objects().size());

		ObjectInstance first = objectRule.objects().get(0);
		assertEquals("obj-user", first.label());
		assertEquals(Map.of("placa", "ABC1D23"), first.pathParameters());
		assertTrue(first.hasPermission("user", "READ"));
		assertFalse(first.hasPermission("admin", "READ"));
		assertTrue(first.hasPermission("admin", "UPDATE"));

		ObjectInstance second = objectRule.objects().get(1);
		assertEquals("object-2", second.label());
		assertTrue(second.hasPermission("admin", "READ"));
		assertFalse(second.hasPermission("user", "READ"));
		assertFalse(second.hasPermission("notuser", "READ"));

		ObjectInstance report = config.ruleFor(endpoints.get(1)).orElseThrow().objects().get(0);
		assertEquals(Map.of("report_id", "7"), report.queryParameters());
	}

	@Test
	void returnsEmptyConfigWhenFileDoesNotExist() throws IOException {
		ObjectAccessConfig config = new ObjectAccessConfigService(
				new FileSystemResource(tempDir.resolve("missing.yaml")), new MockEnvironment())
				.read(authentication, endpoints);
		assertTrue(config.rules().isEmpty());
	}

	@Test
	void rejectsUnknownPermissionUser() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions:
				          - user: ghost
				            function: READ
				        pathParameters: {placa: "ABC1D23"}
				"""));
		assertTrue(error.getMessage().contains("ghost"));
	}

	@Test
	void rejectsUnsupportedPermissionFunction() {
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions:
				          - user: user
				            function: EXECUTE
				        pathParameters: {placa: "ABC1D23"}
				"""));
	}

	@Test
	void rejectsOwnerBasedConfigurationWithoutExplicitPermissions() {
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - owner: user
				        sharedWith: [admin]
				        pathParameters: {placa: "ABC1D23"}
				"""));
	}

	@Test
	void rejectsOperationMissingFromOpenApi() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: DELETE /veiculo/{placa}
				    instances:
				      - permissions: []
				        pathParameters: {placa: "ABC1D23"}
				"""));
		assertTrue(error.getMessage().contains("not declared in the OpenAPI"));
	}

	@Test
	void rejectsMissingOrExtraPathParameters() {
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions: []
				"""));
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions: []
				        pathParameters: {placa: "ABC1D23", other: "2"}
				"""));
	}

	@Test
	void rejectsDuplicateOperationsAndObjectIds() {
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions: []
				        pathParameters: {placa: "ABC1D23"}
				  - operation: GET /veiculo/{placa}
				    instances:
				      - permissions: []
				        pathParameters: {placa: "XYZ9B87"}
				"""));
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances:
				      - id: same
				        permissions: []
				        pathParameters: {placa: "ABC1D23"}
				      - id: same
				        permissions: []
				        pathParameters: {placa: "XYZ9B87"}
				"""));
	}

	@Test
	void rejectsBadOperationFormatAndEmptyInstances() {
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: /veiculo/{placa}
				    instances:
				      - permissions: []
				        pathParameters: {placa: "ABC1D23"}
				"""));
		assertThrows(IllegalArgumentException.class, () -> read("""
				objects:
				  - operation: GET /veiculo/{placa}
				    instances: []
				"""));
	}

	@Test
	void callsEachObjectWithEachUserAndReportsExpectedAccess() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/auth/login", exchange -> {
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			String username = body.contains("\"admin\"") ? "admin" : body.contains("\"notuser\"") ? "notuser" : "user";
			writeResponse(exchange, 200, "{\"access_token\":\"token-" + username + "\"}");
		});
		// Simula uma API vulnerável a BOLA: devolve qualquer objeto a qualquer usuário autenticado.
		server.createContext("/veiculo", exchange -> {
			String authorization = exchange.getRequestHeaders().getFirst("Authorization");
			String placa = exchange.getRequestURI().getPath().replace("/veiculo/", "");
			writeResponse(exchange, authorization == null ? 407 : 200,
					"{\"id\":1,\"placa\":\"" + placa + "\",\"modelo\":\"Fiat Uno\",\"cor\":\"Branco\"}");
		});
		server.start();
		try {
			String base = "http://localhost:" + server.getAddress().getPort();
			AuthenticationConfig config = new AuthenticationConfig(base + "/auth/login", authentication.users());
			ObjectAccessConfig objects = new ObjectAccessConfigService(
					new ByteArrayResource("""
							objects:
							  - operation: GET /veiculo/{placa}
							    instances:
							      - id: obj-user
							        permissions:
							          - user: user
							            function: READ
							        pathParameters: {placa: ABC1D23}
							      - id: obj-admin
							        permissions:
							          - user: admin
							            function: READ
							        pathParameters: {placa: XYZ9B87}
							""".getBytes(StandardCharsets.UTF_8)),
					new MockEnvironment()).read(config, endpoints.subList(0, 1));

			Path reportPath = new EndpointExecutionService(new AuthenticationService(), new CallService())
					.execute(config, objects, endpoints.subList(0, 1), base, Map.of("placa", "GHI5J67"),
							tempDir.resolve("authtest-report.txt"));
			String report = Files.readString(reportPath);

			// 3 usuários autenticados + 1 anônimo, cada um chamando os 2 objetos.
			assertEquals(8, count(report, "Object: "));
			assertEquals(2, count(report, "Expected access: ALLOWED (READ permission)"));
			assertEquals(4, count(report, "Expected access: DENIED (no READ permission)"));
			assertEquals(2, count(report, "Expected access: DENIED (no credentials)"));
			assertEquals(2, count(report, "Expected HTTP status: 200"));
			assertEquals(2, count(report, "Expected HTTP status: 401"));
			assertEquals(2, count(report, "Expected HTTP status: 403"));
			assertEquals(2, count(report, "Expected HTTP status: 407"));
			assertEquals(2, count(report, "Expected HTTP status: 401 (não autorizado a funcionalidade)"));
			assertEquals(2, count(report, "Expected HTTP status: 403 (não tem permissão de acessar o recurso)"));
			assertEquals(2, count(report, "Expected HTTP status: 407 (não há autenticação)"));
			assertTrue(report.contains("Object: obj-admin (permissions: admin:READ)"));
			assertTrue(report.contains("/veiculo/XYZ9B87"));
			assertFalse(report.contains("/veiculo/GHI5J67"));
		} finally {
			server.stop(0);
		}
	}

	private static int count(String text, String fragment) {
		int occurrences = 0;
		for (int index = text.indexOf(fragment); index >= 0; index = text.indexOf(fragment, index + fragment.length())) {
			occurrences++;
		}
		return occurrences;
	}

	private static void writeResponse(
			com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
		byte[] response = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, response.length);
		try (var output = exchange.getResponseBody()) {
			output.write(response);
		}
	}
}
