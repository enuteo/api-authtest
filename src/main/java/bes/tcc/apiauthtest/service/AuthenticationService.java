package bes.tcc.apiauthtest.service;

import bes.tcc.apiauthtest.dto.AuthenticationConfig;
import bes.tcc.apiauthtest.dto.AuthenticationUser;
import bes.tcc.apiauthtest.dto.LoginRequest;
import bes.tcc.apiauthtest.dto.TokenResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.time.Duration;
import org.springframework.stereotype.Service;

@Service
public class AuthenticationService {
	private final ObjectMapper objectMapper = new ObjectMapper();
	private final HttpClient httpClient;

	public AuthenticationService() {
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.build();
	}

	public TokenResponse authenticate(AuthenticationConfig config, AuthenticationUser user) {
		String requestBody;
		try {
			requestBody = objectMapper.writeValueAsString(new LoginRequest(user.username(), user.password()));
		} catch (JsonProcessingException exception) {
			throw new AuthenticationFailureException(
					"Could not serialize authentication request.",
					config.url(),
					Map.of(),
					"",
					null,
					Map.of(),
					null,
					exception);
		}

		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(config.url()))
					.timeout(Duration.ofSeconds(30))
					.header("Content-Type", "application/json")
					.header("Accept", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(requestBody))
					.build();
		} catch (IllegalArgumentException exception) {
			throw new AuthenticationFailureException(
					"Could not create authentication request: " + exception.getMessage(),
					config.url(),
					Map.of("Content-Type", List.of("application/json"), "Accept", List.of("application/json")),
					requestBody,
					null,
					Map.of(),
					null,
					exception);
		}

		HttpResponse<String> response;
		try {
			response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
		} catch (IOException exception) {
			throw authenticationFailure("Authentication request failed: " + exception.getMessage(),
					request, requestBody, null, exception);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw authenticationFailure("Authentication request was interrupted.",
					request, requestBody, null, exception);
		}
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw authenticationFailure(
					"Authentication API returned HTTP " + response.statusCode() + ".",
					request, requestBody, response, null);
		}

		TokenResponse tokenResponse;
		try {
			tokenResponse = objectMapper.readValue(response.body(), TokenResponse.class);
		} catch (JsonProcessingException exception) {
			throw authenticationFailure(
					"Authentication API returned an invalid token response.",
					request, requestBody, response, exception);
		}
		if (tokenResponse == null
				|| tokenResponse.accessToken() == null
				|| tokenResponse.accessToken().isBlank()) {
			throw authenticationFailure(
					"Authentication API response did not contain an access token.",
					request, requestBody, response, null);
		}
		return tokenResponse;
	}

	private AuthenticationFailureException authenticationFailure(
			String message,
			HttpRequest request,
			String requestBody,
			HttpResponse<String> response,
			Throwable cause) {
		return new AuthenticationFailureException(
				message,
				request.uri().toString(),
				request.headers().map(),
				requestBody,
				response == null ? null : response.statusCode(),
				response == null ? Map.of() : response.headers().map(),
				response == null ? null : response.body(),
				cause);
	}
}
