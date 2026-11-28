package bes.tcc.apiauthtest.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter 
@Setter 
@AllArgsConstructor 
public class Endpoint {

    private String url;
    private String method;
    private String operationId;
    private String summary;
	private List<String> requiredRoles;

	public Endpoint(String url, String method, String operationId, String summary) {
		this(url, method, operationId, summary, List.of());
	}
    
}
