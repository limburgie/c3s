package be.webfactor.c3s.controller;

import be.webfactor.c3s.contentrepository.ContentRepositoryFactory;
import be.webfactor.c3s.controller.helper.site.SiteAssetStoreResolver;
import be.webfactor.c3s.renderer.PageRendererFactory;
import be.webfactor.c3s.renderer.cache.CaffeinePageCache;
import be.webfactor.c3s.shopping.ShoppingCartService;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import be.webfactor.c3s.siteassetstore.domain.Page;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that a url without language prefix on a multilingual site redirects to the visitor's language, keeping the
 * whole path (page params such as a blog article's slug) and the query string.
 */
class PageControllerLanguageRedirectTest {

	private PageController controller;

	@BeforeEach
	void setUp() {
		SiteAssetStore store = mock(SiteAssetStore.class);
		when(store.getLocales()).thenReturn(List.of(Locale.of("nl"), Locale.of("en")));
		when(store.getIndexPage()).thenReturn(Page.builder().friendlyUrl("home").name("home").build());

		SiteAssetStoreResolver resolver = mock(SiteAssetStoreResolver.class);
		when(resolver.forRequest(any(HttpServletRequest.class))).thenReturn(store);

		controller = new PageController(resolver, mock(PageRendererFactory.class), mock(ContentRepositoryFactory.class),
				mock(ShoppingCartService.class), new CaffeinePageCache(new SimpleMeterRegistry()));
	}

	@Test
	void redirectsIndexToLanguageRoot() {
		assertEquals("/en/", redirect("/", null, null));
	}

	@Test
	void redirectsPage() {
		assertEquals("/en/chalet", redirect("/chalet", null, null));
	}

	@Test
	void keepsPageParams() {
		assertEquals("/en/blog/my-article", redirect("/blog/my-article", null, null));
		assertEquals("/en/blog/2", redirect("/blog/2", null, null));
	}

	@Test
	void keepsQueryString() {
		assertEquals("/en/blog/my-article?utm_source=x&gclid=1", redirect("/blog/my-article", "utm_source=x&gclid=1", null));
	}

	@Test
	void usesBrowserLanguage() {
		assertEquals("/nl/blog/my-article", redirect("/blog/my-article", null, Locale.of("nl", "BE")));
	}

	private String redirect(String path, String queryString, Locale browserLocale) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
		request.setAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE, path);
		request.setQueryString(queryString);
		if (browserLocale != null) {
			request.addPreferredLocale(browserLocale);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		controller.friendlyUrl(request, response, null);
		assertEquals(302, response.getStatus());
		return response.getHeader("Location");
	}
}
