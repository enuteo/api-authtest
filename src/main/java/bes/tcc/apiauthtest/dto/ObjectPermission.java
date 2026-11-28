package bes.tcc.apiauthtest.dto;

import java.util.Locale;

public record ObjectPermission(String username, String function) {

	public ObjectPermission {
		function = function.toUpperCase(Locale.ROOT);
	}
}
