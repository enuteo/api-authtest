package bes.tcc.apiauthtest.service;

import java.util.List;
import java.util.Map;

public class AuthenticationFailureException extends RuntimeException {
	private final String requestUrl;
	private final Map<String, List<String>> requestHeaders;
	private final String requestBody;
	private final Integer responseStatus;
	private final Map<String, List<String>> responseHeaders;
	private final String responseBody;

	public AuthenticationFailureException(
			String message,
			String requestUrl,
			Map<String, List<String>> requestHeaders,
			String requestBody,
			Integer responseStatus,
			Map<String, List<String>> responseHeaders,
			String responseBody,
			Throwable cause) {
		super(message, cause);
		this.requestUrl = requestUrl;
		this.requestHeaders = immutableHeaders(requestHeaders);
		this.requestBody = requestBody;
		this.responseStatus = responseStatus;
		this.responseHeaders = immutableHeaders(responseHeaders);
		this.responseBody = responseBody;
	}

	public String requestUrl() {
		return requestUrl;
	}

	public Map<String, List<String>> requestHeaders() {
		return requestHeaders;
	}

	public String requestBody() {
		return requestBody;
	}

	public Integer responseStatus() {
		return responseStatus;
	}

	public Map<String, List<String>> responseHeaders() {
		return responseHeaders;
	}

	public String responseBody() {
		return responseBody;
	}

	private static Map<String, List<String>> immutableHeaders(Map<String, List<String>> headers) {
		if (headers == null) {
			return Map.of();
		}
		return headers.entrySet().stream()
				.collect(java.util.stream.Collectors.toUnmodifiableMap(
						Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
	}
}
