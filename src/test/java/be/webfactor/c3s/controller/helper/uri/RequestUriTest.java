package be.webfactor.c3s.controller.helper.uri;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that {@link RequestUri#baseUrlOf} gives the scheme, host and port the visitor used, leaving out the
 * scheme's default port.
 */
class RequestUriTest {

	@Test
	void leavesOutDefaultHttpsPort() {
		assertEquals("https://www.example.com", RequestUri.baseUrlOf(request("https", "www.example.com", 443)));
	}

	@Test
	void leavesOutDefaultHttpPort() {
		assertEquals("http://www.example.com", RequestUri.baseUrlOf(request("http", "www.example.com", 80)));
	}

	@Test
	void keepsOtherPorts() {
		assertEquals("http://test.example.com:8080", RequestUri.baseUrlOf(request("http", "test.example.com", 8080)));
		assertEquals("https://www.example.com:8443", RequestUri.baseUrlOf(request("https", "www.example.com", 8443)));
	}

	private MockHttpServletRequest request(String scheme, String host, int port) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
		request.setScheme(scheme);
		request.setServerName(host);
		request.setServerPort(port);
		return request;
	}
}
