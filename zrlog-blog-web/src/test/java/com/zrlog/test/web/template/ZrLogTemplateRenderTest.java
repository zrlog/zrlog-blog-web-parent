package com.zrlog.blog.web.template;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.hibegin.common.dao.DataSourceWrapper;
import com.hibegin.common.dao.dto.PageData;
import com.hibegin.http.HttpMethod;
import com.hibegin.http.HttpVersion;
import com.hibegin.http.server.ApplicationContext;
import com.hibegin.http.server.api.HttpRequest;
import com.hibegin.http.server.api.HttpResponse;
import com.hibegin.http.server.config.RequestConfig;
import com.hibegin.http.server.config.ServerConfig;
import com.hibegin.http.server.web.Controller;
import com.hibegin.http.server.web.cookie.Cookie;
import com.zrlog.blog.web.interceptor.BlogPageInterceptor;
import com.zrlog.blog.web.interceptor.BlogStaticResourceInterceptor;
import com.zrlog.blog.web.plugin.BlogPageStaticSitePlugin;
import com.zrlog.business.plugin.StaticSitePlugin;
import com.zrlog.business.plugin.StaticSiteRenderer;
import com.zrlog.business.plugin.type.StaticSiteType;
import com.zrlog.common.CacheService;
import com.zrlog.common.Constants;
import com.zrlog.common.TokenService;
import com.zrlog.common.ZrLogConfig;
import com.zrlog.common.cache.dto.PluginDTO;
import com.zrlog.common.cache.dto.TagDTO;
import com.zrlog.common.cache.dto.TypeDTO;
import com.zrlog.common.cache.dto.UserBasicDTO;
import com.zrlog.common.cache.vo.BaseDataInitVO;
import com.zrlog.common.vo.AdminFullTokenVO;
import com.zrlog.common.vo.PublicWebSiteInfo;
import com.zrlog.data.dto.ArticleBasicDTO;
import com.zrlog.plugin.BaseStaticSitePlugin;
import com.zrlog.plugin.IPlugin;
import com.zrlog.plugin.Plugins;
import com.zrlog.web.WebSiteInfoProvider;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ZrLogTemplateRenderTest {

    @Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();
    private com.zrlog.common.ZrLogConfig applicationConfig;

    private static boolean canGeneratorHtml(HttpRequest request, boolean staticHtml)
            throws Exception {
        return ZrLogTemplateRender.catGeneratorHtml(request, staticHtml);
    }

    private static HttpRequest request(String uri, String userAgent) {
        return (HttpRequest)
                Proxy.newProxyInstance(
                        ZrLogTemplateRenderTest.class.getClassLoader(),
                        new Class[] {HttpRequest.class},
                        (proxy, method, args) -> {
                            if ("getUri".equals(method.getName())) {
                                return uri;
                            }
                            if ("getHeader".equals(method.getName())
                                    && "User-Agent".equals(args[0])) {
                                return userAgent;
                            }
                            if ("toString".equals(method.getName())) {
                                return "HttpRequestProxy";
                            }
                            return null;
                        });
    }

    private static HttpRequest templateRequest(String uri) {
        return templateRequest(uri, null, new HashMap<>());
    }

    private static HttpRequest templateRequest(String uri, Cookie[] cookies) {
        return templateRequest(uri, cookies, new HashMap<>());
    }

    private static HttpRequest templateRequest(
            String uri, Cookie[] cookies, Map<String, Object> attrs) {
        return templateRequest(uri, cookies, attrs, null);
    }

    private static HttpRequest templateRequest(
            String uri, Cookie[] cookies, Map<String, Object> attrs, String acceptLanguage) {
        return templateRequest(uri, cookies, attrs, acceptLanguage, "");
    }

    private static HttpRequest templateRequest(
            String uri,
            Cookie[] cookies,
            Map<String, Object> attrs,
            String acceptLanguage,
            String query) {
        RequestConfig requestConfig = new RequestConfig();
        ServerConfig serverConfig = new ServerConfig();
        return (HttpRequest)
                Proxy.newProxyInstance(
                        ZrLogTemplateRenderTest.class.getClassLoader(),
                        new Class[] {HttpRequest.class},
                        (proxy, method, args) -> {
                            if ("getUri".equals(method.getName())) {
                                return uri;
                            }
                            if ("getUrl".equals(method.getName())) {
                                return uri;
                            }
                            if ("getFullUrl".equals(method.getName())) {
                                return "https://blog.example.com" + uri;
                            }
                            if ("getQueryStr".equals(method.getName())) {
                                return query;
                            }
                            if ("getContextPath".equals(method.getName())) {
                                return "";
                            }
                            if ("getCreateTime".equals(method.getName())) {
                                return System.currentTimeMillis();
                            }
                            if ("getMethod".equals(method.getName())) {
                                return HttpMethod.GET;
                            }
                            if ("getCookies".equals(method.getName())) {
                                return cookies;
                            }
                            if ("getAttr".equals(method.getName())) {
                                return attrs;
                            }
                            if ("getHeader".equals(method.getName()) && "Host".equals(args[0])) {
                                return "blog.example.com";
                            }
                            if ("getHeader".equals(method.getName())
                                    && "Accept-Language".equals(args[0])) {
                                return acceptLanguage;
                            }
                            if ("getHeaderMap".equals(method.getName())) {
                                return Collections.singletonMap("Host", "blog.example.com");
                            }
                            if ("getScheme".equals(method.getName())) {
                                return "https";
                            }
                            if ("getRequestConfig".equals(method.getName())) {
                                return requestConfig;
                            }
                            if ("getServerConfig".equals(method.getName())) {
                                return serverConfig;
                            }
                            if ("getHttpVersion".equals(method.getName())) {
                                return HttpVersion.HTTP_1_1;
                            }
                            if ("toString".equals(method.getName())) {
                                return "HttpRequestProxy";
                            }
                            return null;
                        });
    }

    private static Path staticPreviewRoot() throws Exception {
        Path cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        Path root =
                Files.isDirectory(cwd.resolve("zrlog-freemarker-template")) ? cwd : cwd.getParent();
        Path staticPath = root.resolve("static");
        Files.createDirectories(staticPath);
        return staticPath;
    }

    private static PageData<ArticleBasicDTO> previewPageData() {
        return new PageData<>(
                2L,
                Arrays.asList(
                        previewArticle(1L, "hello-world", "Hello World"),
                        previewArticle(2L, "template-preview", "Template Preview")),
                1L,
                10L);
    }

    private static ArticleBasicDTO previewArticle(Long id, String alias, String title) {
        ArticleBasicDTO article = new ArticleBasicDTO();
        article.setLogId(id);
        article.setAlias(alias);
        article.setTitle(title);
        article.setDigest("This is a template-www preview article for visual validation.");
        article.setCanComment(true);
        article.setClick(12L);
        article.setCommentSize(1L);
        article.setReleaseTime("2026-06-02T10:00:00");
        article.setTypeAlias("default");
        article.setTypeName("Default");
        article.setTypeUrl("/sort/default");
        article.setUrl("/" + alias + ".html");
        article.setThumbnail("");
        return article;
    }

    private static TypeDTO previewType() {
        TypeDTO type = new TypeDTO();
        type.setId(1L);
        type.setAlias("default");
        type.setTypeName("Default");
        type.setTypeamount(2L);
        type.setUrl("/sort/default.html");
        return type;
    }

    private static PluginDTO systemPlugin(String pluginName) {
        PluginDTO plugin = new PluginDTO();
        plugin.setPluginName(pluginName);
        plugin.setSystem(true);
        return plugin;
    }

    private static List<TypeDTO> previewTypes() {
        return Collections.singletonList(previewType());
    }

    private static List<PluginDTO> previewPlugins() {
        return Collections.singletonList(systemPlugin("types"));
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    @Test
    public void shouldNotCacheStaticPluginRequestsAsGeneratedHtml() throws Exception {
        withConfig(
                true,
                cache ->
                        assertFalse(
                                canGeneratorHtml(
                                        request(
                                                "/article.html",
                                                BaseStaticSitePlugin.STATIC_USER_AGENT),
                                        true)));
    }

    @Test
    public void shouldNotCacheHtmlWhenStaticGenerationIsDisabled() throws Exception {
        withConfig(
                false,
                cache -> assertFalse(canGeneratorHtml(request("/article.html", null), false)));
    }

    @Test
    public void shouldOnlyCacheHtmlRequestsWhenStaticGenerationIsEnabled() throws Exception {
        withConfig(
                true,
                cache -> {
                    assertTrue(canGeneratorHtml(request("/article.html", null), true));
                    assertFalse(canGeneratorHtml(request("/assets/app.css", null), true));
                });
    }

    @Test
    public void shouldInitializeDefaultTemplateAndCheckTemplateFileExistence() throws Exception {
        withConfig(
                false,
                cache -> {
                    ZrLogTemplateRender render =
                            new ZrLogTemplateRender(
                                    templateRequest("/missing.html"),
                                    cache,
                                    applicationConfig == null
                                            ? null
                                            : applicationConfig.getTokenService(),
                                    null,
                                    null,
                                    applicationConfig.getPlugin(StaticSitePlugin.class),
                                    applicationConfig.getResponseConfig());

                    assertTrue(render.existsByTemplateName("index"));
                    assertFalse(render.existsByTemplateName("missing-template-file"));
                });
    }

    @Test
    public void shouldRejectDirectRenderMethods() throws Exception {
        withConfig(
                false,
                cache -> {
                    ZrLogTemplateRender render =
                            new ZrLogTemplateRender(
                                    templateRequest("/missing.html"),
                                    cache,
                                    applicationConfig == null
                                            ? null
                                            : applicationConfig.getTokenService(),
                                    null,
                                    null,
                                    applicationConfig.getPlugin(StaticSitePlugin.class),
                                    applicationConfig.getResponseConfig());

                    assertThrows(RuntimeException.class, () -> render.render("index"));
                    assertThrows(
                            RuntimeException.class,
                            () ->
                                    render.render(
                                            new ByteArrayInputStream(
                                                    "index".getBytes(StandardCharsets.UTF_8))));
                });
    }

    @Test
    public void shouldRenderDefaultTemplateAndTransformHtml() throws Exception {
        withConfig(
                false,
                cache -> {
                    ZrLogTemplateRender render =
                            new ZrLogTemplateRender(
                                    templateRequest("/empty.html"),
                                    cache,
                                    applicationConfig == null
                                            ? null
                                            : applicationConfig.getTokenService(),
                                    null,
                                    null,
                                    applicationConfig.getPlugin(StaticSitePlugin.class),
                                    applicationConfig.getResponseConfig());

                    String html = render.renderByTemplateName("empty");

                    assertNotNull(html);
                    assertTrue(html.contains("graalvm native image build"));
                    assertTrue(html.contains("<!--"));
                });
    }

    private BlogPageStaticSitePlugin publicPageCache(CacheService cache) throws Exception {
        // withConfig restores the caller's cache path after each test.
        System.setProperty("sws.cache.path", temporaryFolder.newFolder("pages").getAbsolutePath());
        return new BlogPageStaticSitePlugin(
                new StaticSiteRenderer(
                        new RequestConfig(),
                        applicationConfig.getResponseConfig(),
                        new ApplicationContext(new ServerConfig())),
                cache::getPublicWebSiteInfo,
                "",
                () -> null);
    }

    private String renderIndex(
            HttpRequest request,
            CacheService cache,
            TokenService tokens,
            BlogPageStaticSitePlugin site)
            throws Exception {
        request.getAttr().put("data", previewPageData());
        return new ZrLogTemplateRender(
                        request,
                        cache,
                        tokens,
                        null,
                        null,
                        site,
                        applicationConfig.getResponseConfig())
                .renderByTemplateName("index");
    }

    @Test
    public void requestRenderedPagesJoinThePublicCacheAndRetireOnWithdrawal() throws Exception {
        withConfig(
                true,
                cache -> {
                    var site = publicPageCache(cache);
                    try {
                        var interceptor =
                                new BlogStaticResourceInterceptor(
                                        () -> site, cache::cachedPublicVisibility);
                        for (String uri : new String[] {"/", "/all-2.html"}) {
                            var request = templateRequest(uri);
                            assertTrue(
                                    interceptor.doInterceptor(request, mock(HttpResponse.class)));
                            String html = renderIndex(request, cache, null, site);
                            assertTrue(html.contains("Template Preview"));
                            assertEquals(
                                    html, Files.readString(site.loadCacheFile(request).toPath()));
                            assertFalse(
                                    interceptor.doInterceptor(
                                            templateRequest(uri), mock(HttpResponse.class)));
                        }
                        site.invalidatePublicPages();
                        for (String uri : new String[] {"/", "/all-2.html"}) {
                            assertFalse(site.loadCacheFile(templateRequest(uri)).exists());
                            assertTrue(
                                    interceptor.doInterceptor(
                                            templateRequest(uri), mock(HttpResponse.class)));
                        }
                    } finally {
                        site.stop();
                    }
                });
    }

    @Test
    public void signedInPreviewAndQueryResponsesNeverPopulateSharedPages() throws Exception {
        withConfig(
                true,
                cache -> {
                    var site = publicPageCache(cache);
                    try {
                        var interceptor =
                                new BlogStaticResourceInterceptor(
                                        () -> site, cache::cachedPublicVisibility);
                        var signedIn = templateRequest("/");
                        var tokens = mock(TokenService.class);
                        when(tokens.getAdminTokenVO(any())).thenReturn(new AdminFullTokenVO());
                        var preview =
                                templateRequest(
                                        "/",
                                        Cookie.saxToCookie(
                                                "template="
                                                        + Constants.TEMPLATE_BASE_PATH
                                                        + "template-www"));
                        var search =
                                templateRequest(
                                        "/search.html", null, new HashMap<>(), null, "key=preview");
                        for (HttpRequest request : List.of(signedIn, preview, search)) {
                            assertTrue(
                                    interceptor.doInterceptor(request, mock(HttpResponse.class)));
                            String html =
                                    renderIndex(
                                            request,
                                            cache,
                                            request == signedIn ? tokens : null,
                                            site);
                            assertTrue(html.contains("Template Preview"));
                            assertFalse(site.loadCacheFile(request).exists());
                            assertTrue(site.publishedPages().isEmpty());
                        }
                    } finally {
                        site.stop();
                    }
                });
    }

    @Test
    public void shouldGenerateTemplateWwwIndexPreviewHtml() throws Exception {
        TestStaticSitePlugin staticSitePlugin = new TestStaticSitePlugin("/generated/template-www");
        withConfig(
                true,
                staticSitePlugin,
                cache -> {
                    Map<String, Object> attrs = new HashMap<>();
                    attrs.put("data", previewPageData());
                    HttpRequest request =
                            templateRequest(
                                    "/index.html",
                                    Cookie.saxToCookie(
                                            "template="
                                                    + Constants.TEMPLATE_BASE_PATH
                                                    + "template-www"),
                                    attrs);
                    ZrLogTemplateRender render =
                            new ZrLogTemplateRender(
                                    request,
                                    cache,
                                    applicationConfig == null
                                            ? null
                                            : applicationConfig.getTokenService(),
                                    null,
                                    null,
                                    applicationConfig.getPlugin(StaticSitePlugin.class),
                                    applicationConfig.getResponseConfig());

                    String html = render.renderByTemplateName("index");
                    Path output = staticSitePlugin.loadCacheFile(request).toPath();
                    String staticHtml = Files.readString(output, StandardCharsets.UTF_8);

                    assertTrue(Files.exists(output));
                    assertTrue(html.contains("action=\"/search\""));
                    assertTrue(staticHtml.contains("Template Preview"));
                    assertTrue(html.contains("<nav"));
                    assertTrue(html.contains("Template Preview"));
                    assertTrue(html.contains("Default"));
                    assertTrue(html.contains("12 阅读"));
                    assertTrue(html.contains("阅读全文"));
                    assertTrue(html.contains("flex items-stretch gap-2"));
                    assertTrue(html.contains("min-w-0 h-11 flex-1"));
                    assertTrue(html.contains("h-11 shrink-0 inline-flex"));

                    HttpRequest englishRequest =
                            templateRequest(
                                    "/index-en",
                                    Cookie.saxToCookie(
                                            "template="
                                                    + Constants.TEMPLATE_BASE_PATH
                                                    + "template-www"),
                                    attrs,
                                    "en-US");
                    String englishHtml =
                            new ZrLogTemplateRender(
                                            englishRequest,
                                            cache,
                                            applicationConfig == null
                                                    ? null
                                                    : applicationConfig.getTokenService(),
                                            null,
                                            null,
                                            applicationConfig.getPlugin(StaticSitePlugin.class),
                                            applicationConfig.getResponseConfig())
                                    .renderByTemplateName("index");
                    assertTrue(englishHtml.contains("12 views"));
                    assertTrue(englishHtml.contains("Read more"));
                });
    }

    @Test
    public void shouldRenderExactOpenGraphUrlForDefaultTemplate() throws Exception {
        withConfig(
                false,
                cache -> {
                    Map<String, Object> attrs = new HashMap<>();
                    attrs.put("data", previewPageData());
                    HttpRequest request = templateRequest("/all-3", null, attrs);

                    var responseConfig = applicationConfig.getResponseConfig();
                    cache.getPublicWebSiteInfo().setHost("configured.example");
                    String html =
                            new ZrLogTemplateRender(
                                            request, cache, null, null, null, null, responseConfig)
                                    .renderByTemplateName("index");

                    assertTrue(
                            html.contains(
                                    "<meta property=\"og:url\" content=\"//configured.example/all-3\">"));
                });
    }

    @Test
    public void shouldShowPinnedMarkerOnlyOnDefaultTemplateHomePage() throws Exception {
        withConfig(
                false,
                cache -> {
                    PageData<ArticleBasicDTO> data = previewPageData();
                    data.getRows().get(0).setSticky(1);
                    Map<String, Object> homeAttrs = new HashMap<>();
                    homeAttrs.put("data", data);
                    String homeHtml =
                            new ZrLogTemplateRender(
                                            templateRequest("/all-1", null, homeAttrs),
                                            cache,
                                            applicationConfig == null
                                                    ? null
                                                    : applicationConfig.getTokenService(),
                                            null,
                                            null,
                                            applicationConfig.getPlugin(StaticSitePlugin.class),
                                            applicationConfig.getResponseConfig())
                                    .renderByTemplateName("index");
                    Map<String, Object> searchAttrs = new HashMap<>();
                    searchAttrs.put("data", data);
                    searchAttrs.put("tipsType", "Search");
                    searchAttrs.put("tipsName", "Pinned");
                    String searchHtml =
                            new ZrLogTemplateRender(
                                            templateRequest("/search/Pinned-1", null, searchAttrs),
                                            cache,
                                            applicationConfig == null
                                                    ? null
                                                    : applicationConfig.getTokenService(),
                                            null,
                                            null,
                                            applicationConfig.getPlugin(StaticSitePlugin.class),
                                            applicationConfig.getResponseConfig())
                                    .renderByTemplateName("page");

                    assertTrue(homeHtml.contains("class=\"post-card-pinned\""));
                    assertFalse(searchHtml.contains("class=\"post-card-pinned\""));
                });
    }

    @Test
    public void shouldReturnNotFoundWithoutCachingMissingDetail() throws Exception {
        TestStaticSitePlugin staticPlugin = new TestStaticSitePlugin("/generated/not-found");
        withConfig(
                true,
                staticPlugin,
                cache -> {
                    for (String path :
                            new String[] {"/missing", "/missing.html", "/error/404.html"}) {
                        HttpRequest request = templateRequest(path);
                        request.getServerConfig()
                                .getRouter()
                                .addMapper("/detail", PageFixtureController.class, "detail");
                        HttpResponse response = mock(HttpResponse.class);
                        List<String> bodies = new ArrayList<>();
                        doAnswer(
                                        call -> {
                                            bodies.add(
                                                    new String(
                                                            ((InputStream) call.getArgument(0))
                                                                    .readAllBytes(),
                                                            StandardCharsets.UTF_8));
                                            return null;
                                        })
                                .when(response)
                                .write(any(InputStream.class), eq(404));
                        new BlogPageInterceptor(
                                        renderRequest ->
                                                new ZrLogTemplateRender(
                                                        renderRequest,
                                                        cache,
                                                        null,
                                                        null,
                                                        null,
                                                        staticPlugin,
                                                        applicationConfig.getResponseConfig()))
                                .doInterceptor(request, response);
                        verify(response).write(any(InputStream.class), eq(404));
                        verify(response).setContentType("text/html;charset=UTF-8");
                        verify(response, never()).renderHtmlStr(anyString());
                        assertEquals(1, bodies.size());
                        assertTrue(bodies.get(0).contains("404"));
                        assertFalse(staticPlugin.loadCacheFile(request).exists());
                    }
                });
    }

    @Test
    public void shouldKeepEmptyListAndSearchSuccessful() throws Exception {
        withConfig(
                false,
                cache -> {
                    for (String path :
                            new String[] {"/all-1", "/sort/empty", "/search/no-results"}) {
                        Map<String, Object> attrs = new HashMap<>();
                        attrs.put(
                                "data", new PageData<ArticleBasicDTO>(0L, Collections.emptyList()));
                        HttpRequest request = templateRequest(path, null, attrs);
                        for (String route : new String[] {"/index", "/sort", "/search"}) {
                            request.getServerConfig()
                                    .getRouter()
                                    .addMapper(route, PageFixtureController.class, "page");
                        }
                        HttpResponse response = mock(HttpResponse.class);
                        new BlogPageInterceptor(
                                        renderRequest ->
                                                new ZrLogTemplateRender(
                                                        renderRequest,
                                                        cache,
                                                        null,
                                                        null,
                                                        null,
                                                        null,
                                                        applicationConfig.getResponseConfig()))
                                .doInterceptor(request, response);
                        verify(response).renderHtmlStr(anyString());
                        verify(response, never()).write(any(InputStream.class), eq(404));
                    }
                });
    }

    private void withConfig(boolean generatorHtmlStatus, ThrowingRunnable runnable)
            throws Exception {
        withConfig(generatorHtmlStatus, null, runnable);
    }

    private void withConfig(
            boolean generatorHtmlStatus,
            StaticSitePlugin staticSitePlugin,
            ThrowingRunnable runnable)
            throws Exception {
        String previousRootPath = System.getProperty("sws.root.path");
        String previousStaticPath = System.getProperty("sws.static.path");
        String previousCachePath = System.getProperty("sws.cache.path");
        try {
            System.setProperty("sws.root.path", temporaryFolder.newFolder().getAbsolutePath());
            if (staticSitePlugin != null) {
                String staticPath = staticPreviewRoot().toString();
                System.setProperty("sws.static.path", staticPath);
                System.setProperty("sws.cache.path", staticPath);
            }
            applicationConfig = new TestZrLogConfig(generatorHtmlStatus, staticSitePlugin);
            runnable.run(((TestZrLogConfig) applicationConfig).cacheForTest());
        } finally {
            restoreProperty("sws.root.path", previousRootPath);
            restoreProperty("sws.static.path", previousStaticPath);
            restoreProperty("sws.cache.path", previousCachePath);
        }
    }

    private interface ThrowingRunnable {
        void run(CacheService cache) throws Exception;
    }

    public static class PageFixtureController extends Controller {
        public String detail() {
            return "detail";
        }

        public String page() {
            return "page";
        }
    }

    private static class TestStaticSitePlugin implements StaticSitePlugin {
        private final com.zrlog.common.vo.PublicWebSiteInfo site =
                new com.zrlog.common.vo.PublicWebSiteInfo();
        private final String contextPath;
        private final Map<String, HandleState> handleStatusPageMap = new HashMap<>();
        private final Lock parseLock = new ReentrantLock();
        private final List<File> cacheFiles = new ArrayList<>();

        TestStaticSitePlugin(String contextPath) {
            this.contextPath = contextPath;
        }

        @Override
        public com.zrlog.common.vo.PublicWebSiteInfo getSiteInfo() {
            return site;
        }

        @Override
        public String getVersionFileName() {
            return "version.txt";
        }

        @Override
        public String getDbCacheKey() {
            return "template.www.preview.version";
        }

        @Override
        public String getContextPath() {
            return contextPath;
        }

        @Override
        public String getDefaultLang() {
            return Constants.DEFAULT_LANGUAGE;
        }

        @Override
        public Map<String, HandleState> getHandleStatusPageMap() {
            return handleStatusPageMap;
        }

        @Override
        public Lock getParseLock() {
            return parseLock;
        }

        @Override
        public Executor getExecutorService() {
            return Runnable::run;
        }

        @Override
        public List<File> getCacheFiles() {
            return cacheFiles;
        }

        @Override
        public StaticSiteType getType() {
            return StaticSiteType.BLOG;
        }

        @Override
        public boolean start() {
            return true;
        }

        @Override
        public boolean isStarted() {
            return true;
        }

        @Override
        public boolean stop() {
            return true;
        }
    }

    private static class TestZrLogConfig extends ZrLogConfig {
        private final boolean generatorHtmlStatus;
        private final StaticSitePlugin staticSitePlugin;

        TestZrLogConfig(boolean generatorHtmlStatus) {
            this(generatorHtmlStatus, null);
        }

        TestZrLogConfig(boolean generatorHtmlStatus, StaticSitePlugin staticSitePlugin) {
            super(18080, null, "");
            this.generatorHtmlStatus = generatorHtmlStatus;
            this.staticSitePlugin = staticSitePlugin;
        }

        @Override
        public boolean isInstalled() {
            return false;
        }

        @Override
        public DataSourceWrapper configDatabase() {
            return null;
        }

        @Override
        public <T> T getWebSetup(Class<T> capability) {
            if (capability == WebSiteInfoProvider.class) {
                CacheService cache = cacheForTest();
                return cache == null
                        ? null
                        : capability.cast((WebSiteInfoProvider) cache::getPublicWebSiteInfo);
            }
            return super.getWebSetup(capability);
        }

        private CacheService cacheForTest() {
            return new TestCacheService(generatorHtmlStatus);
        }

        @Override
        protected TokenService initTokenService() {
            return null;
        }

        @Override
        public List<IPlugin> getBasePluginList() {
            return new Plugins();
        }

        @Override
        public Plugins getAllPlugins() {
            Plugins plugins = new Plugins();
            if (staticSitePlugin != null) {
                plugins.add(staticSitePlugin);
            }
            return plugins;
        }
    }

    private static class TestCacheService implements CacheService {
        private final PublicWebSiteInfo publicWebSiteInfo = new PublicWebSiteInfo();

        TestCacheService(boolean generatorHtmlStatus) {
            publicWebSiteInfo.setGenerator_html_status(generatorHtmlStatus);
            publicWebSiteInfo.setTemplate(Constants.getDefaultTemplatePath());
            publicWebSiteInfo.setLanguage(Constants.DEFAULT_LANGUAGE);
            publicWebSiteInfo.setTitle("ZrLog");
            publicWebSiteInfo.setSecond_title("Theme Preview");
            publicWebSiteInfo.setKeywords("zrlog,template,www");
            publicWebSiteInfo.setDescription("blog");
            publicWebSiteInfo.setStaticResourceHost("");
            publicWebSiteInfo.setHost("blog.example.com");
            publicWebSiteInfo.setIcp("");
            publicWebSiteInfo.setWebCm("");
        }

        @Override
        public long getWebSiteVersion() {
            return 0;
        }

        @Override
        public PublicWebSiteInfo getPublicWebSiteInfo() {
            return publicWebSiteInfo;
        }

        @Override
        public BaseDataInitVO getInitData() {
            BaseDataInitVO initData = new BaseDataInitVO();
            initData.setWebSite(getPublicWebSiteInfo());
            initData.setTypes(previewTypes());
            initData.setPlugins(previewPlugins());
            return initData;
        }

        @Override
        public BaseDataInitVO refreshInitData() {
            return getInitData();
        }

        @Override
        public List<TypeDTO> getArticleTypes() {
            return previewTypes();
        }

        @Override
        public List<TagDTO> getTags() {
            return Collections.emptyList();
        }

        @Override
        public UserBasicDTO getUserInfoById(Long userId) {
            return null;
        }

        @Override
        public Map<String, Object> getTemplateConfigMapWithCache(String template) {
            return Collections.emptyMap();
        }
    }
}
