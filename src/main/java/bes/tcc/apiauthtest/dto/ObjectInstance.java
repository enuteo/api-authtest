package bes.tcc.apiauthtest.dto;

import java.util.List;
import java.util.Map;

/**
 * Um objeto usado nos testes de BOLA: os parâmetros que o identificam na requisição
 * e as permissões explícitas de cada usuário.
 */
public record ObjectInstance(
		String label,
		Map<String, String> pathParameters,
		Map<String, String> queryParameters,
		List<ObjectPermission> permissions) {

	public ObjectInstance {
		pathParameters = pathParameters == null ? Map.of() : Map.copyOf(pathParameters);
		queryParameters = queryParameters == null ? Map.of() : Map.copyOf(queryParameters);
		permissions = permissions == null ? List.of() : List.copyOf(permissions);
	}

	public boolean hasPermission(String username, String function) {
		return permissions.stream().anyMatch(permission ->
				permission.username().equals(username) && permission.function().equalsIgnoreCase(function));
	}
}
