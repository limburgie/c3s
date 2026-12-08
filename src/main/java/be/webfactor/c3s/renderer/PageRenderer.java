package be.webfactor.c3s.renderer;

import java.util.HashMap;
import java.util.Map;

import be.webfactor.c3s.shopping.ShoppingCartThreadLocal;
import lombok.AllArgsConstructor;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import be.webfactor.c3s.contentrepository.ContentRepository;
import be.webfactor.c3s.controller.PageController;
import be.webfactor.c3s.controller.helper.uri.RequestUriThreadLocal;
import be.webfactor.c3s.siteassetstore.domain.LocationThreadLocal;
import be.webfactor.c3s.siteassetstore.domain.Page;
import be.webfactor.c3s.siteassetstore.domain.Template;
import be.webfactor.c3s.siteassetstore.SiteAssetStore;
import be.webfactor.c3s.templateparser.TemplateParser;

@AllArgsConstructor
public class PageRenderer {

	private static final String API_TEMPLATE_VAR = "api";
	private static final String SITE_TEMPLATE_VAR = "site";
	private static final String REQUEST_TEMPLATE_VAR = "request";
	private static final String URI_TEMPLATE_VAR = "uri";
	private static final String INSERTS_TEMPLATE_VAR = "inserts";
	private static final String I18N_TEMPLATE_VAR = "i18n";
	private static final String SHOPPING_CART_VAR = "cart";

	private final SiteAssetStore siteAssetStore;
	private final TemplateParser templateParser;
	private final ContentRepository contentRepository;

    public String render(Page page, String[] params) {
		String result = doRender(page, params);

		Document doc = Jsoup.parse(result);
		doc.body().append(String.format("<script src=\"%s\"></script>", PageController.EDIT_URL_JS_PATH));

		return doc.html();
	}

	/**
	 * Renders a site template that is not a page, such as a root file like {@code llms.txt}, and returns its output as
	 * is: it gets the same globals as a page ({@code request.page} is {@code null} and there are no params or inserts),
	 * but no HTML post-processing and no edit script, so it may produce any content type.
	 */
	public String renderStandaloneTemplate(String templateName, String templateContents) {
		return templateParser.parse(templateName, templateContents, createContext(null, new String[0]), siteAssetStore);
	}

	private Map<String, Object> createContext(Page page, String[] params) {
		Map<String, Object> context = new HashMap<>();

		context.put(API_TEMPLATE_VAR, contentRepository == null ? null : contentRepository.getApi());
		context.put(SITE_TEMPLATE_VAR, new SiteContext(siteAssetStore.getSiteName(), siteAssetStore.getPages(false), siteAssetStore.getLocales()));
		context.put(REQUEST_TEMPLATE_VAR, new RequestContext(page, params, LocationThreadLocal.getLocaleContext().locale(), RequestUriThreadLocal.getBaseUrl()));
		context.put(URI_TEMPLATE_VAR, new UriHelper(siteAssetStore.getIndexPageFriendlyUrl()));
		context.put(I18N_TEMPLATE_VAR, new I18n(siteAssetStore.getResourceBundle()));
		context.put(SHOPPING_CART_VAR, ShoppingCartThreadLocal.getShoppingCart());

		return context;
	}

	private String doRender(Page page, String[] params) {
		Map<String, Object> context = createContext(page, params);

		if (page.isTemplated()) {
			addParsedInsertsToContext(page.getName(), page.getInserts(), context);

			return renderTemplate(page.getTemplate(), context);
		}

		return templateParser.parse(page.getName(), page.getContents(), context, siteAssetStore);
	}

	private String renderTemplate(Template template, Map<String, Object> context) {
		if (template.getContents() != null) {
			return templateParser.parse(template.getName(), template.getContents(), context, siteAssetStore);
		}

		addParsedInsertsToContext(template.getName(), template.getInserts(), context);

		return renderTemplate(template.getExtendedTemplate(), context);
	}

	private void addParsedInsertsToContext(String templateName, Map<String, String> inserts, Map<String, Object> context) {
		Map<String, String> parsedInserts = new HashMap<>();

		inserts.forEach((key, value) -> parsedInserts.put(key, templateParser.parse(templateName, value, context, siteAssetStore)));

		if (!context.containsKey(INSERTS_TEMPLATE_VAR)) {
			context.put(INSERTS_TEMPLATE_VAR, new HashMap<String, String>());
		}

		((Map<String, Object>) context.get(INSERTS_TEMPLATE_VAR)).putAll(parsedInserts);
	}
}