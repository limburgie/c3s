package be.webfactor.c3s.renderer.cache;

import be.webfactor.c3s.siteassetstore.domain.LocaleContext;

/**
 * Identifies a rendered page: the site (its asset store repository id), the locale context (locale and whether the
 * URI is locale prefixed, which both influence the rendered links) and the path. For a page that is the request's base
 * URL followed by the path without locale prefix, which holds the friendly URL and the path params: templates can
 * print the base URL ({@code request.baseUrl}) and several virtual hosts may serve the same site. The query string is
 * not part of the key as templates cannot read it.
 * <p>
 * The sitemap is cached under the site's absolute sitemap URL as path: it contains absolute URLs, and several virtual
 * hosts may serve the same site. llms.txt is cached under its absolute request URL the same way.
 */
public record PageCacheKey(String site, LocaleContext localeContext, String path) {
}
