package be.webfactor.c3s.controller.helper.uri;

import be.webfactor.c3s.siteassetstore.domain.LocaleContext;
import be.webfactor.c3s.siteassetstore.domain.Page;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Getter;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class RequestUri {

    private final String path;
    private final List<Locale> supportedLocales;
    private final Page indexPage;
    private Locale requestLocale;
    private boolean hasLocalePrefix;

    @Getter
    private final LocaleContext localeContext;

    public RequestUri(HttpServletRequest request, SiteAssetStore siteAssetStore) {
        path = ((String) request.getAttribute(HandlerMapping.PATH_WITHIN_HANDLER_MAPPING_ATTRIBUTE)).substring(1);
        supportedLocales = siteAssetStore.getLocales();
        indexPage = siteAssetStore.getIndexPage();

        initLocale();

        localeContext = new LocaleContext(requestLocale, requestLocale == null, hasLocalePrefix);
    }

    private void initLocale() {
        if (supportedLocales.isEmpty()) {
            return;
        }

        if (supportedLocales.size() == 1) {
            requestLocale = supportedLocales.get(0);
        }

        Optional<String> firstUriPart = getUriParts(0).findFirst();
        if (firstUriPart.isPresent()) {
            Optional<Locale> locale = supportedLocales.stream()
                    .filter(supportedLocale -> supportedLocale.getLanguage().equals(firstUriPart.get()))
                    .findFirst();

            if (locale.isPresent()) {
                hasLocalePrefix = true;
                requestLocale = locale.get();
            }
        }
    }

    /**
     * Returns the scheme, host and port the visitor used, such as {@code https://www.example.com}, without a trailing
     * slash; the port only when it is not the scheme's default. Behind a proxy this relies on the forwarded headers
     * being applied to the request (Spring Boot does so on Kubernetes).
     */
    public static String baseUrlOf(HttpServletRequest request) {
        String scheme = request.getScheme();
        int port = request.getServerPort();
        boolean defaultPort = port <= 0 || ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);

        return scheme + "://" + request.getServerName() + (defaultPort ? "" : ":" + port);
    }

    public String[] getParams() {
        return getUriParts(hasLocalePrefix ? 2 : 1).toArray(String[]::new);
    }

    public String getFriendlyUrl() {
        return getUriParts(hasLocalePrefix ? 1 : 0).findFirst().filter(s -> !s.isEmpty()).orElse(indexPage.getFriendlyUrl());
    }

    public String getPathWithoutLocalePrefix() {
        return getUriParts(hasLocalePrefix ? 1 : 0).collect(Collectors.joining("/"));
    }

    /**
     * Whether this url shows the index page under another url than {@link #getIndexPath()}: the index page's own
     * friendly url ({@code /en/home}, {@code /home}) or the language root without trailing slash ({@code /en}).
     */
    public boolean isIndexAlias() {
        String pathWithoutLocalePrefix = getPathWithoutLocalePrefix();

        if (indexPage != null && pathWithoutLocalePrefix.equals(indexPage.getFriendlyUrl())) {
            return true;
        }

        return hasLocalePrefix && pathWithoutLocalePrefix.isEmpty() && !path.endsWith("/");
    }

    /**
     * The one url of the index page in this url's language: {@code /en/} with a language prefix, otherwise {@code /}.
     */
    public String getIndexPath() {
        return hasLocalePrefix ? "/" + requestLocale.getLanguage() + "/" : "/";
    }

    private Stream<String> getUriParts(int skip) {
        return Stream.of(path.split("/")).skip(skip);
    }
}
