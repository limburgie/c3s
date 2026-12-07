package be.webfactor.c3s.renderer;

import be.webfactor.c3s.controller.helper.uri.RequestUriThreadLocal;
import be.webfactor.c3s.siteassetstore.domain.LocationThreadLocal;
import be.webfactor.c3s.siteassetstore.domain.Page;

public class UriHelper {

    private final String indexFriendlyUrl;

    /**
     * @param indexFriendlyUrl the friendly url of the site's index page, or {@code null} if it has none: links to it get
     *                         the index url ({@code /en/}), the one url the index page is served at
     */
    public UriHelper(String indexFriendlyUrl) {
        this.indexFriendlyUrl = indexFriendlyUrl;
    }

    public String ofIndex() {
        return ofIndex(LocationThreadLocal.getLocaleContext().locale().getLanguage());
    }

    public String ofIndex(String language) {
        StringBuilder sb = new StringBuilder("/");

        if (LocationThreadLocal.getLocaleContext().uriLocalePrefixed()) {
            sb.append(language).append("/");
        }

        return sb.toString();
    }

    public String ofCurrent() {
        return of(RequestUriThreadLocal.getCurrentUri());
    }

    public String ofCurrent(String language) {
        return of(RequestUriThreadLocal.getCurrentUri(), language);
    }

    public String of(Page page) {
        return of(page, LocationThreadLocal.getLocaleContext().locale().getLanguage());
    }

    public String of(Page page, String language) {
        return of(page.getFriendlyUrl(), language);
    }

    public String of(String friendlyUrl) {
        return of(friendlyUrl, LocationThreadLocal.getLocaleContext().locale().getLanguage());
    }

    private String of(String friendlyUrl, String language) {
        if (indexFriendlyUrl != null && indexFriendlyUrl.equals(friendlyUrl)) {
            return ofIndex(language);
        }

        StringBuilder sb = new StringBuilder("/");

        if (LocationThreadLocal.getLocaleContext().uriLocalePrefixed()) {
            sb.append(language).append("/");
        }

        sb.append(friendlyUrl);

        return sb.toString();
    }
}
