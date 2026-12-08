package be.webfactor.c3s.controller;

import be.webfactor.c3s.controller.helper.site.SiteAssetStoreResolver;
import be.webfactor.c3s.controller.helper.uri.RequestUri;
import be.webfactor.c3s.controller.helper.uri.RequestUriThreadLocal;
import be.webfactor.c3s.controller.sitemap.Sitemap;
import be.webfactor.c3s.controller.sitemap.SitemapBuilder;
import be.webfactor.c3s.renderer.PageRendererFactory;
import be.webfactor.c3s.renderer.cache.PageCache;
import be.webfactor.c3s.renderer.cache.PageCacheKey;
import be.webfactor.c3s.siteassetstore.SiteAssetNotFoundException;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import be.webfactor.c3s.siteassetstore.domain.LocaleContext;
import be.webfactor.c3s.siteassetstore.domain.LocationThreadLocal;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Serves the well-known root files that browsers, search engines and AI agents request directly: favicons, the
 * sitemap, robots.txt and llms.txt.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class SeoController {

	public static final String SITEMAP_PATH = "/sitemap.xml";
	public static final String LLMS_TXT_PATH = "/llms.txt";
	private static final String ROBOTS_TXT_FILENAME = "robots.txt";
	private static final String LLMS_TXT_TEMPLATE = "llms.txt.ftl";
	private static final String FAVICON_FOLDER = AssetController.ASSETS_PREFIX + "img/favicon";
	private static final String FAVICON_ICO_FILENAME = "favicon.ico";
	private static final String FAVICON_SVG_FILENAME = "favicon.svg";
	/**
	 * Language of llms.txt without a language prefix, when the site has it: AI assistants and agents expect English.
	 */
	private static final String LLMS_TXT_DEFAULT_LANGUAGE = "en";
	private static final MediaType TEXT_MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);
	/**
	 * Purges cover content edits and site deploys, the TTL covers content that becomes visible over time, such as
	 * items with a date filter.
	 */
	private static final long SITEMAP_CACHE_TTL_SECONDS = TimeUnit.DAYS.toSeconds(1);
	/**
	 * Like the sitemap, but shorter: llms.txt typically shows date-dependent content, such as prices of the current
	 * season.
	 */
	private static final long LLMS_TXT_CACHE_TTL_SECONDS = TimeUnit.HOURS.toSeconds(1);

	private final SiteAssetStoreResolver siteAssetStoreResolver;
	private final SitemapBuilder sitemapBuilder;
	private final PageCache pageCache;
	private final PageRendererFactory pageRendererFactory;

	@GetMapping("/" + FAVICON_ICO_FILENAME)
	public ResponseEntity<byte[]> faviconIco(HttpServletRequest request) {
		return favicon(request, FAVICON_ICO_FILENAME, "image/x-icon");
	}

	@GetMapping("/" + FAVICON_SVG_FILENAME)
	public ResponseEntity<byte[]> faviconSvg(HttpServletRequest request) {
		return favicon(request, FAVICON_SVG_FILENAME, "image/svg+xml");
	}

	private ResponseEntity<byte[]> favicon(HttpServletRequest request, String fileName, String mediaType) {
		byte[] data = siteAssetStoreResolver.forRequest(request).readAsset(FAVICON_FOLDER + "/" + fileName);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS))
				.contentType(MediaType.parseMediaType(mediaType))
				.body(data);
	}

	/**
	 * Serves the sitemap from the page cache, so it is purged together with the site's pages. An incomplete sitemap
	 * (content repository failure) is served but not cached.
	 */
	@GetMapping(value = SITEMAP_PATH, produces = MediaType.TEXT_XML_VALUE)
	public ResponseEntity<String> sitemap(HttpServletRequest request) throws MalformedURLException {
		SiteAssetStore siteAssetStore = siteAssetStoreResolver.forRequest(request);
		PageCacheKey cacheKey = new PageCacheKey(siteAssetStore.getBaseUrl(), new LocaleContext(), sitemapBuilder.getSitemapUrl(request));

		String sitemapXml = pageCache.getOrRenderConditionally(cacheKey, SITEMAP_CACHE_TTL_SECONDS, () -> {
			try {
				Sitemap sitemap = sitemapBuilder.generate(request, siteAssetStore);
				return new PageCache.Rendered(sitemap.xml(), sitemap.complete());
			} catch (MalformedURLException e) {
				throw new UncheckedIOException(e);
			}
		});

		return ResponseEntity.ok()
				.cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS))
				.contentType(MediaType.TEXT_XML)
				.body(sitemapXml);
	}

	/**
	 * Serves the site's own robots.txt from the root of its asset store if it has one, otherwise a default that
	 * allows all crawling and points crawlers to the sitemap.
	 */
	@GetMapping(value = "/" + ROBOTS_TXT_FILENAME, produces = MediaType.TEXT_PLAIN_VALUE)
	public ResponseEntity<String> robotsTxt(HttpServletRequest request) throws MalformedURLException {
		SiteAssetStore siteAssetStore = siteAssetStoreResolver.forRequest(request);

		String robotsTxt;
		try {
			robotsTxt = siteAssetStore.readResource(ROBOTS_TXT_FILENAME);
		} catch (SiteAssetNotFoundException e) {
			robotsTxt = "User-agent: *\nAllow: /\n\nSitemap: " + sitemapBuilder.getSitemapUrl(request) + "\n";
		}

		return ResponseEntity.ok()
				.cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS))
				.contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
				.body(robotsTxt);
	}

	/**
	 * Serves llms.txt, a Markdown summary of the site for AI assistants and agents (see llmstxt.org), rendered from the
	 * site's own {@code llms.txt.ftl} template at the root of its asset store. Rendered in English when the site has
	 * it, otherwise in its first locale. 404 when the site has no such template.
	 */
	@GetMapping(LLMS_TXT_PATH)
	public ResponseEntity<String> llmsTxt(HttpServletRequest request) {
		SiteAssetStore siteAssetStore = siteAssetStoreResolver.forRequest(request);

		return renderLlmsTxt(request, siteAssetStore, defaultLlmsTxtLocale(siteAssetStore));
	}

	/**
	 * Serves llms.txt in one of the languages of a multilingual site, e.g. {@code /nl/llms.txt}. 404 for a language the
	 * site doesn't have, and on a site with a single language (its pages have no language prefix either).
	 */
	@GetMapping("/{language}" + LLMS_TXT_PATH)
	public ResponseEntity<String> localizedLlmsTxt(HttpServletRequest request, @PathVariable String language) {
		SiteAssetStore siteAssetStore = siteAssetStoreResolver.forRequest(request);
		List<Locale> locales = siteAssetStore.getLocales();
		Optional<Locale> locale = locales.stream().filter(l -> l.getLanguage().equals(language)).findFirst();

		if (locales.size() < 2 || locale.isEmpty()) {
			return ResponseEntity.notFound().build();
		}

		return renderLlmsTxt(request, siteAssetStore, locale.get());
	}

	private static Locale defaultLlmsTxtLocale(SiteAssetStore siteAssetStore) {
		List<Locale> locales = siteAssetStore.getLocales();

		return locales.stream()
				.filter(locale -> locale.getLanguage().equals(LLMS_TXT_DEFAULT_LANGUAGE))
				.findFirst()
				.orElse(locales.isEmpty() ? null : locales.get(0));
	}

	/**
	 * Renders llms.txt from the site's template in the given locale (null: the site has no locales), and caches it in
	 * the page cache per absolute URL, so it is purged together with the site's pages. Links in the output get a
	 * language prefix like the site's pages do, also when the file itself has none. A template error answers 500 with
	 * an empty body rather than the HTML error page, since the response is not HTML.
	 */
	private ResponseEntity<String> renderLlmsTxt(HttpServletRequest request, SiteAssetStore siteAssetStore, Locale locale) {
		String template;
		try {
			template = siteAssetStore.readResource(LLMS_TXT_TEMPLATE);
		} catch (SiteAssetNotFoundException e) {
			return ResponseEntity.notFound().build();
		}

		LocaleContext localeContext = new LocaleContext(locale, locale == null, siteAssetStore.getLocales().size() > 1);
		PageCacheKey cacheKey = new PageCacheKey(siteAssetStore.getBaseUrl(), localeContext, request.getRequestURL().toString());

		LocaleContext originalLocaleContext = LocationThreadLocal.getLocaleContext();
		String originalUri = RequestUriThreadLocal.getCurrentUri();
		String originalBaseUrl = RequestUriThreadLocal.getBaseUrl();
		try {
			LocationThreadLocal.setLocaleContext(localeContext);
			// uri.ofCurrent(language) then links to llms.txt in another language, e.g. /nl/llms.txt
			RequestUriThreadLocal.setCurrentUri(LLMS_TXT_PATH.substring(1));
			RequestUriThreadLocal.setBaseUrl(RequestUri.baseUrlOf(request));

			String body = pageCache.getOrRender(cacheKey, LLMS_TXT_CACHE_TTL_SECONDS,
					() -> pageRendererFactory.forSiteAssetStore(siteAssetStore).renderStandaloneTemplate(LLMS_TXT_TEMPLATE, template));

			return ResponseEntity.ok()
					.cacheControl(CacheControl.maxAge(LLMS_TXT_CACHE_TTL_SECONDS, TimeUnit.SECONDS))
					.contentType(TEXT_MARKDOWN)
					.body(body);
		} catch (RuntimeException e) {
			log.error("Could not render {} for {}", LLMS_TXT_TEMPLATE, request.getRequestURL(), e);
			return ResponseEntity.internalServerError().build();
		} finally {
			LocationThreadLocal.setLocaleContext(originalLocaleContext);
			RequestUriThreadLocal.setCurrentUri(originalUri);
			RequestUriThreadLocal.setBaseUrl(originalBaseUrl);
		}
	}
}
