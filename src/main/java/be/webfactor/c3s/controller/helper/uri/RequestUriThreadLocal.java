package be.webfactor.c3s.controller.helper.uri;

public class RequestUriThreadLocal extends ThreadLocal<String> {

	private static final ThreadLocal<String> CURRENT_URI = ThreadLocal.withInitial(() -> null);
	private static final ThreadLocal<String> BASE_URL = ThreadLocal.withInitial(() -> null);

	public static void setCurrentUri(String currentUri) {
		CURRENT_URI.set(currentUri);
	}

	public static String getCurrentUri() {
		return CURRENT_URI.get();
	}

	/**
	 * Sets the base URL of the current request, as {@link RequestUri#baseUrlOf} returns it.
	 */
	public static void setBaseUrl(String baseUrl) {
		BASE_URL.set(baseUrl);
	}

	public static String getBaseUrl() {
		return BASE_URL.get();
	}
}
