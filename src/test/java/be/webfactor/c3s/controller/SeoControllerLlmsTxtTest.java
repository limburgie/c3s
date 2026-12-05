package be.webfactor.c3s.controller;

import be.webfactor.c3s.controller.helper.site.SiteAssetStoreResolver;
import be.webfactor.c3s.controller.helper.uri.RequestUriThreadLocal;
import be.webfactor.c3s.controller.sitemap.SitemapBuilder;
import be.webfactor.c3s.renderer.PageRenderer;
import be.webfactor.c3s.renderer.PageRendererFactory;
import be.webfactor.c3s.renderer.cache.CaffeinePageCache;
import be.webfactor.c3s.siteassetstore.SiteAssetNotFoundException;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import be.webfactor.c3s.siteassetstore.domain.LocaleContext;
import be.webfactor.c3s.siteassetstore.domain.LocationThreadLocal;
import be.webfactor.c3s.templateparser.TemplateParserException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Verifies that llms.txt is rendered from the site's own root template in the right locale, as Markdown, cached per
 * language with the site's pages, and answers an empty 500 on a template error.
 */
class SeoControllerLlmsTxtTest {

	private static final Locale NL = Locale.of("nl", "BE");
	private static final Locale EN = Locale.of("en", "US");

	private final SiteAssetStore store = mock(SiteAssetStore.class);
	private final PageRenderer renderer = mock(PageRenderer.class);
	private final AtomicReference<LocaleContext> renderedLocaleContext = new AtomicReference<>();
	private final AtomicReference<String> renderedUri = new AtomicReference<>();

	private CaffeinePageCache pageCache;
	private SeoController controller;

	@BeforeEach
	void setUp() {
		when(store.getBaseUrl()).thenReturn("site");
		when(store.getLocales()).thenReturn(List.of(NL, EN));
		when(store.readResource("llms.txt.ftl")).thenReturn("llms template");

		SiteAssetStoreResolver resolver = mock(SiteAssetStoreResolver.class);
		when(resolver.forRequest(any(HttpServletRequest.class))).thenReturn(store);

		PageRendererFactory rendererFactory = mock(PageRendererFactory.class);
		when(rendererFactory.forSiteAssetStore(store)).thenReturn(renderer);

		pageCache = new CaffeinePageCache(new SimpleMeterRegistry());
		ReflectionTestUtils.setField(pageCache, "enabled", true);
		ReflectionTestUtils.setField(pageCache, "maxEntries", 1000L);
		ReflectionTestUtils.invokeMethod(pageCache, "init");

		controller = new SeoController(resolver, mock(SitemapBuilder.class), pageCache, rendererFactory);
	}

	private void renders(String templateName, String... outputs) {
		when(renderer.renderStandaloneTemplate(eq(templateName), any())).thenAnswer(invocation -> {
			renderedLocaleContext.set(LocationThreadLocal.getLocaleContext());
			renderedUri.set(RequestUriThreadLocal.getCurrentUri());
			return outputs[0];
		}).thenReturn(outputs.length > 1 ? outputs[1] : outputs[0]);
	}

	@Test
	void llmsTxtIsMarkdownInEnglishWithPrefixedLinks() {
		renders("llms.txt.ftl", "# Site");

		ResponseEntity<String> response = controller.llmsTxt(request("/llms.txt"));

		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals("# Site", response.getBody());
		assertEquals(MediaType.parseMediaType("text/markdown;charset=UTF-8"), response.getHeaders().getContentType());
		assertEquals(EN, renderedLocaleContext.get().locale());
		assertTrue(renderedLocaleContext.get().uriLocalePrefixed());
		assertEquals("llms.txt", renderedUri.get());
		verify(renderer).renderStandaloneTemplate("llms.txt.ftl", "llms template");
	}

	@Test
	void llmsTxtFallsBackToFirstLocaleWithoutEnglish() {
		when(store.getLocales()).thenReturn(List.of(NL, Locale.of("fr", "BE")));
		renders("llms.txt.ftl", "# Site");

		controller.llmsTxt(request("/llms.txt"));

		assertEquals(NL, renderedLocaleContext.get().locale());
	}

	@Test
	void localizedLlmsTxtUsesThatLanguage() {
		renders("llms.txt.ftl", "# Site");

		ResponseEntity<String> response = controller.localizedLlmsTxt(request("/nl/llms.txt"), "nl");

		assertEquals(HttpStatus.OK, response.getStatusCode());
		assertEquals(NL, renderedLocaleContext.get().locale());
	}

	@Test
	void localizedLlmsTxtIsNotFoundForOtherLanguagesAndSingleLanguageSites() {
		assertEquals(HttpStatus.NOT_FOUND, controller.localizedLlmsTxt(request("/de/llms.txt"), "de").getStatusCode());

		when(store.getLocales()).thenReturn(List.of(NL));
		assertEquals(HttpStatus.NOT_FOUND, controller.localizedLlmsTxt(request("/nl/llms.txt"), "nl").getStatusCode());
		verifyNoInteractions(renderer);
	}

	@Test
	void notFoundWithoutTemplate() {
		when(store.readResource("llms.txt.ftl")).thenThrow(new SiteAssetNotFoundException("llms.txt.ftl"));

		assertEquals(HttpStatus.NOT_FOUND, controller.llmsTxt(request("/llms.txt")).getStatusCode());
		verifyNoInteractions(renderer);
	}

	@Test
	void templateErrorIsEmptyServerErrorAndNotCached() {
		when(renderer.renderStandaloneTemplate(eq("llms.txt.ftl"), any())).thenThrow(new TemplateParserException(new RuntimeException("broken"))).thenReturn("# Site");

		ResponseEntity<String> failed = controller.llmsTxt(request("/llms.txt"));
		assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, failed.getStatusCode());
		assertNull(failed.getBody());

		assertEquals("# Site", controller.llmsTxt(request("/llms.txt")).getBody());
	}

	@Test
	void cachedPerLanguageAndPurgedWithPages() {
		renders("llms.txt.ftl", "en1", "nl1");

		assertEquals("en1", controller.llmsTxt(request("/llms.txt")).getBody());
		assertEquals("nl1", controller.localizedLlmsTxt(request("/nl/llms.txt"), "nl").getBody());
		assertEquals("en1", controller.llmsTxt(request("/llms.txt")).getBody());
		verify(renderer, times(2)).renderStandaloneTemplate(eq("llms.txt.ftl"), any());

		pageCache.invalidate("site");
		controller.llmsTxt(request("/llms.txt"));
		verify(renderer, times(3)).renderStandaloneTemplate(eq("llms.txt.ftl"), any());
	}

	@Test
	void restoresRequestState() {
		LocaleContext pageLocaleContext = new LocaleContext(NL, false, true);
		LocationThreadLocal.setLocaleContext(pageLocaleContext);
		RequestUriThreadLocal.setCurrentUri("chalet");
		renders("llms.txt.ftl", "# Site");

		controller.llmsTxt(request("/llms.txt"));

		assertEquals(pageLocaleContext, LocationThreadLocal.getLocaleContext());
		assertEquals("chalet", RequestUriThreadLocal.getCurrentUri());
	}

	private static MockHttpServletRequest request(String path) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
		request.setServerName("www.example.com");
		return request;
	}
}
