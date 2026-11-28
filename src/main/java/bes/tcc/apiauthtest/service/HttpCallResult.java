package bes.tcc.apiauthtest.service;

import java.net.http.HttpResponse;

public record HttpCallResult(HttpResponse<String> response, String requestBody) {
}
