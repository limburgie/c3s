package be.webfactor.c3s.controller;

import be.webfactor.c3s.contentrepository.ContentRepository;
import be.webfactor.c3s.contentrepository.ContentRepositoryConnection;
import be.webfactor.c3s.contentrepository.ContentRepositoryFactory;
import be.webfactor.c3s.contentrepository.domain.ContentItem;
import be.webfactor.c3s.controller.exception.PageNotFoundException;
import be.webfactor.c3s.controller.helper.site.SiteAssetStoreResolver;
import be.webfactor.c3s.controller.helper.uri.RequestUri;
import be.webfactor.c3s.controller.helper.uri.RequestUriThreadLocal;
import be.webfactor.c3s.renderer.PageRendererFactory;
import be.webfactor.c3s.renderer.cache.PageCache;
import be.webfactor.c3s.renderer.cache.PageCacheKey;
import be.webfactor.c3s.shopping.ShoppingCart;
import be.webfactor.c3s.shopping.ShoppingCartService;
import be.webfactor.c3s.shopping.ShoppingCartThreadLocal;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import be.webfactor.c3s.siteassetstore.domain.LocaleContext;
import be.webfactor.c3s.siteassetstore.domain.LocationThreadLocal;
import be.webfactor.c3s.siteassetstore.domain.Page;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.logging.LogFactory;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Slf4j
@Order(2)
@RestController
@RequiredArgsConstructor
public class PageController {

	private static final String C3S_PREFIX = "/c3s/";
	private static final String EDIT_URL_JS_FILENAME = "c3s-edit-url.js";
	public static final String EDIT_URL_JS_PATH = C3S_PREFIX + EDIT_URL_JS_FILENAME;
	private static final String TEXT_HTML_UTF8 = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8).toString();

	private final SiteAssetStoreResolver siteAssetStoreResolver;
	private final PageRendererFactory pageRendererFactory;
	private final ContentRepositoryFactory contentRepositoryFactory;
	private final ShoppingCartService shoppingCartService;
	private final PageCache pageCache;

	@GetMapping(EDIT_URL_JS_PATH)
	public ResponseEntity<byte[]> editUrlJavascript() throws IOException {
		try (InputStream jsResource = getClass().getClassLoader().getResourceAsStream(EDIT_URL_JS_FILENAME)) {
			if (jsResource == null) {
				return ResponseEntity.notFound().build();
			}

			return ResponseEntity.ok()
					.cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS))
					.contentType(MediaType.valueOf("application/javascript"))
					.body(IOUtils.toByteArray(jsResource));
		}
	}

	@GetMapping(C3S_PREFIX + "**")
	public void editUrl(HttpServletRequest request, HttpServletResponse response) {
		String requestUri = (String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE);
		String contentItemId = StringUtils.removeStart(requestUri, C3S_PREFIX);

		ContentRepositoryConnection repoConnection = siteAssetStoreResolver.forRequest(request).getContentRepositoryConnection();
		ContentRepository contentRepository = repoConnection == null ? null : contentRepositoryFactory.forConnection(repoConnection);

		if (contentRepository != null) {
			ContentItem contentItem = contentRepository.getApi().findById(contentItemId);

			if (contentItem != null) {
				response.setHeader(HttpHeaders.LOCATION, contentItem.getEditUrl());
				response.setStatus(HttpServletResponse.SC_MOVED_PERMANENTLY);
			}
		}
	}

	@GetMapping("/**")
	public String friendlyUrl(HttpServletRequest request, HttpServletResponse response, @CookieValue(value = ShoppingCart.COOKIE_NAME, required = false) String shoppingCartEncoded) {
		response.setContentType(TEXT_HTML_UTF8);
		shoppingCartService.initializeShoppingCart(shoppingCartEncoded);

		SiteAssetStore siteAssetStore = siteAssetStoreResolver.forRequest(request);
		RequestUri requestUri = new RequestUri(request, siteAssetStore);
		// Set before anything renders, the error page included: Tomcat reuses threads, so it would otherwise hold the host of
		// an earlier request
		String baseUrl = RequestUri.baseUrlOf(request);
		RequestUriThreadLocal.setBaseUrl(baseUrl);

		LocaleContext localeContext = requestUri.getLocaleContext();

		if (isLocale(requestUri.getFriendlyUrl())) {
			return errorPage(siteAssetStore, null, response, HttpServletResponse.SC_NOT_FOUND);
		}

		if (!localeContext.uriLocalePrefixed() && siteAssetStore.getLocales().size() > 1) {
			// Keep the whole path and the query string: /blog/my-article?utm_source=x goes to /en/blog/my-article?utm_source=x
			// The index page's own url goes straight to the language root: /home goes to /en/, not to /en/home.
			String language = getBestMatchingLanguage(request, siteAssetStore.getLocales());
			String path = requestUri.isIndexAlias() ? "" : requestUri.getPathWithoutLocalePrefix();
			return redirect(response, HttpServletResponse.SC_MOVED_TEMPORARILY, "/" + language + "/" + path, request.getQueryString());
		}

		// The index page has one url per language (/en/, or / without language prefix), the one the sitemap lists:
		// /en and /en/home redirect to it permanently, so search engines don't index the same page several times.
		if (requestUri.isIndexAlias()) {
			return redirect(response, HttpServletResponse.SC_MOVED_PERMANENTLY, requestUri.getIndexPath(), request.getQueryString());
		}

		RequestUriThreadLocal.setCurrentUri(requestUri.getPathWithoutLocalePrefix());
		LocationThreadLocal.setLocaleContext(localeContext);
		PageCacheKey cacheKey = new PageCacheKey(siteAssetStore.getBaseUrl(), localeContext, baseUrl + "/" + requestUri.getPathWithoutLocalePrefix());
		return friendlyUrl(requestUri.getFriendlyUrl(), requestUri.getParams(), cacheKey, siteAssetStore, response);
	}

	private String redirect(HttpServletResponse response, int status, String location, String queryString) {
		response.setHeader(HttpHeaders.LOCATION, location + (queryString == null ? "" : "?" + queryString));
		response.setStatus(status);
		return null;
	}

	private boolean isLocale(String friendlyUrl) {
		return Arrays.stream(Locale.getAvailableLocales()).map(Locale::getLanguage).distinct().anyMatch(lang -> lang.equals(friendlyUrl));
	}

	private String getBestMatchingLanguage(HttpServletRequest request, List<Locale> siteLocales) {
		List<String> siteLanguages = siteLocales.stream().map(Locale::getLanguage).distinct().toList();

		return Collections.list(request.getLocales()).stream()
				.filter(locale -> siteLanguages.contains(locale.getLanguage()))
				.findFirst().orElse(siteLocales.get(0)).getLanguage();
	}

	private String friendlyUrl(String friendlyUrl, String[] params, PageCacheKey cacheKey, SiteAssetStore siteAssetStore, HttpServletResponse response) {
		try {
			Page page = siteAssetStore.getPage(friendlyUrl);
			Supplier<String> renderer = () -> pageRendererFactory.forSiteAssetStore(siteAssetStore).render(page, params);

			// Pages showing a visitor's shopping cart are personal and must neither be served from nor stored in the cache.
			if (!ShoppingCartThreadLocal.getShoppingCart().isEmpty()) {
				return renderer.get();
			}

			// Rendering errors propagate out of the cache without being cached, so only successful (200) renders are cached.
			return pageCache.getOrRender(cacheKey, page.getCacheTtl(), renderer);
		} catch (Throwable e) {
			// A template calling request.notFound() throws PageNotFoundException, wrapped by the template engine.
			boolean notFound = ExceptionUtils.indexOfType(e, PageNotFoundException.class) >= 0;
			return errorPage(siteAssetStore, e, response, notFound ? HttpServletResponse.SC_NOT_FOUND : HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
		}
	}

	private String errorPage(SiteAssetStore siteAssetStore, Throwable exception, HttpServletResponse response, int status) {
		String errorParam = exception == null ? "Page not found" : ExceptionUtils.getStackTrace(exception);
		response.setStatus(status);
		try {
			return pageRendererFactory.forSiteAssetStore(siteAssetStore).render(siteAssetStore.getErrorPage(), new String[] { errorParam });
		} catch (Throwable t) {
			LogFactory.getLog(PageController.class).error(t);
			return null;
		}
	}
}