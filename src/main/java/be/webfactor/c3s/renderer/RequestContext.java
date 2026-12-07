package be.webfactor.c3s.renderer;

import be.webfactor.c3s.controller.exception.PageNotFoundException;
import be.webfactor.c3s.siteassetstore.domain.Page;
import lombok.Value;

import java.util.Locale;

@Value
public class RequestContext {
    Page page;
    String[] params;
    Locale locale;

    /**
     * The scheme, host and port the visitor used, without a trailing slash, such as {@code https://www.example.com}:
     * for absolute URLs such as {@code <link rel="canonical">}. Null outside a request.
     */
    String baseUrl;

    /**
     * Lets a template answer 404 with the site's error page, for a url its page can't show, such as a detail page
     * whose content item doesn't exist: {@code <#if !article?has_content>${request.notFound()}</#if>}. The render
     * stops there and is not cached.
     */
    public void notFound() {
        throw new PageNotFoundException();
    }
}
