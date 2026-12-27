package com.zrlog.blog.web.template;

import com.hibegin.common.util.EnvKit;
import com.hibegin.common.util.LoggerUtil;
import com.hibegin.common.util.StringUtils;
import com.hibegin.http.HttpMethod;
import com.hibegin.http.server.api.HttpRequest;
import com.hibegin.http.server.config.ResponseConfig;
import com.hibegin.http.server.util.PathUtil;
import com.hibegin.template.TemplateRender;
import com.zrlog.blog.freemarker.template.FreemarkerZrLogTemplate;
import com.zrlog.blog.hexo.template.HexoTemplate;
import com.zrlog.blog.web.plugin.BlogPageStaticSitePlugin;
import com.zrlog.blog.web.plugin.TemplateDownloadPlugin;
import com.zrlog.blog.web.template.vo.BasePageInfo;
import com.zrlog.blog.web.template.vo.NotFindPageVO;
import com.zrlog.business.plugin.BodySaveResponse;
import com.zrlog.business.plugin.PluginCorePlugin;
import com.zrlog.business.plugin.StaticRenderContext;
import com.zrlog.business.plugin.StaticSitePlugin;
import com.zrlog.business.service.TemplateInfoHelper;
import com.zrlog.business.template.HtmlTemplateProcessor;
import com.zrlog.business.type.TemplateType;
import com.zrlog.common.CacheService;
import com.zrlog.common.TokenService;
import com.zrlog.common.exception.NotImplementException;
import com.zrlog.common.vo.AdminTokenVO;
import com.zrlog.common.vo.TemplateVO;
import com.zrlog.plugin.BaseStaticSitePlugin;
import java.io.File;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.logging.Logger;

public class ZrLogTemplateRender implements TemplateRender {

    private static final Logger LOGGER = LoggerUtil.getLogger(ZrLogTemplateRender.class);

    private final HttpRequest request;

    private final BasePageInfo pageInfo;

    private final ZrLogTemplate zrLogTemplate;

    private final TokenService tokenService;
    private final PluginCorePlugin pluginCore;
    private final StaticSitePlugin staticSite;
    private final ResponseConfig responseConfig;

    public ZrLogTemplateRender(
            HttpRequest request,
            CacheService cacheService,
            TokenService tokenService,
            PluginCorePlugin pluginCore,
            TemplateDownloadPlugin templateDownload,
            StaticSitePlugin staticSite,
            ResponseConfig responseConfig)
            throws Exception {
        this.tokenService = tokenService;
        this.pluginCore = pluginCore;
        this.staticSite = staticSite;
        this.responseConfig = responseConfig;
        this.request = request;
        this.pageInfo =
                TemplateRenderUtils.fullTemplateInfo(request, cacheService, templateDownload);
        this.zrLogTemplate = setupTemplate(pageInfo, StaticRenderContext.from(request));
    }

    // Render only the template. No plugin dispatch, traffic counters or static page writer.
    public static String preview(BasePageInfo page) throws Exception {
        return setupTemplate(page, null)
                .render(
                        page instanceof com.zrlog.blog.web.template.vo.ArticleListPageVO
                                ? "index"
                                : "detail",
                        page);
    }

    private static void loadClasspathTemplateI18n(BasePageInfo pageInfo, TemplateVO templateVO)
            throws Exception {
        if (!templateVO.isClasspathTemplate()) {
            return;
        }
        String resourcePath =
                pageInfo.getTemplate() + "/language/i18n_" + pageInfo.getLocal() + ".properties";
        try (InputStream inputStream =
                ZrLogTemplateRender.class.getResourceAsStream(resourcePath)) {
            if (Objects.isNull(inputStream)) {
                return;
            }
            Properties properties = new Properties();
            properties.load(inputStream);
            Map<String, Object> resources = pageInfo.get_res();
            if (Objects.isNull(resources)) {
                return;
            }
            for (Map.Entry<Object, Object> entry : properties.entrySet()) {
                String key = entry.getKey().toString();
                if (!resources.containsKey(key)) resources.put(key, entry.getValue());
            }
        }
    }

    /** 处理静态化文件 */
    static boolean catGeneratorHtml(HttpRequest request, boolean staticHtml) {
        if (BaseStaticSitePlugin.isStaticPluginRequest(request)) {
            return false;
        }
        String targetUri = request.getUri();
        if (!staticHtml) {
            return false;
        }
        return targetUri.equals("/") || targetUri.endsWith(".html");
    }

    private static ZrLogTemplate setupTemplate(BasePageInfo pageInfo, StaticRenderContext batch)
            throws Exception {
        TemplateVO templateVO = TemplateInfoHelper.loadTemplateVO(pageInfo.getTemplate());
        if (Objects.isNull(templateVO)) {
            throw new RuntimeException("missing template -> " + pageInfo.getTemplate());
        }
        var resources = pageInfo.get_res();
        if (resources != null
                && templateVO.getTemplateType() == TemplateType.STANDARD
                && templateVO.getConfig() != null) {
            templateVO
                    .getConfig()
                    .forEach(
                            (key, field) -> {
                                if (field != null
                                        && field.getValue() != null
                                        && !resources.containsKey(key)) {
                                    resources.put(key, field.getValue());
                                }
                            });
        }
        loadClasspathTemplateI18n(pageInfo, templateVO);
        ZrLogTemplate template;
        if (templateVO.getTemplateType() == TemplateType.NODE_JS) {
            template = new HexoTemplate(templateVO);
        } else if (templateVO.getTemplateType() == TemplateType.STANDARD) {
            template = new FreemarkerZrLogTemplate(batch);
        } else {
            throw new NotImplementException();
        }
        if (templateVO.isClasspathTemplate()) {
            template.initClassTemplate(pageInfo.getTemplate());
        } else {
            File path = PathUtil.getStaticFile(pageInfo.getTemplate());
            if (!path.exists()) {
                throw new RuntimeException("missing template files -> " + path.getName());
            }
            template.init(path);
        }
        return template;
    }

    public boolean isNotFound() {
        return pageInfo instanceof NotFindPageVO;
    }

    private boolean canPopulatePublicCache(AdminTokenVO admin) {
        if (admin != null
                || request.getMethod() != HttpMethod.GET
                || StringUtils.isNotEmpty(request.getQueryStr())) return false;
        var cookies = request.getCookies();
        return cookies == null
                || Arrays.stream(cookies).noneMatch(cookie -> "template".equals(cookie.getName()));
    }

    public boolean existsByTemplateName(String templateName) {
        File path = PathUtil.getStaticFile(pageInfo.getTemplate());
        if (path.exists() && !TemplateInfoHelper.isDefaultTemplate(pageInfo.getTemplate())) {
            return Arrays.stream(Objects.requireNonNull(path.listFiles()))
                    .anyMatch(e -> e.getName().startsWith(templateName + "."));
        } else {
            return Objects.nonNull(
                    ZrLogTemplateRender.class.getResourceAsStream(
                            pageInfo.getTemplate() + "/" + templateName + ".ftl"));
        }
    }

    @Override
    public String render(InputStream inputStream) {
        throw new NotImplementException();
    }

    @Override
    public String render(String s) {
        throw new NotImplementException();
    }

    @Override
    public String renderByTemplateName(String page) throws Exception {
        if (StringUtils.isNotEmpty(pageInfo.getArrangePlugin())
                && existsByTemplateName("arrange")) {
            page = "arrange";
        }
        long start = System.currentTimeMillis();
        String htmlStr = zrLogTemplate.render(page, pageInfo);
        AdminTokenVO adminTokenVO = null;
        if (Objects.nonNull(tokenService)) {
            adminTokenVO = tokenService.getAdminTokenVO(request);
        }
        HtmlTemplateProcessor pluginTagHande =
                new HtmlTemplateProcessor(
                        request,
                        adminTokenVO,
                        Objects.requireNonNullElse(pageInfo.getStaticResourceBaseUrl(), "/"),
                        pluginCore);
        String realHtmlStr = pluginTagHande.transform(htmlStr);
        if (EnvKit.isDevMode()) {
            LOGGER.info(
                    "Render "
                            + request.getUri()
                            + " page, used time "
                            + (System.currentTimeMillis() - start)
                            + "ms");
        }
        if (pluginTagHande.hasFailedPlugin()
                || isNotFound()
                || !catGeneratorHtml(
                        request,
                        Boolean.TRUE.equals(pageInfo.getWebs().getGenerator_html_status()))) {
            return realHtmlStr;
        }
        if (staticSite instanceof BlogPageStaticSitePlugin) {
            if (canPopulatePublicCache(adminTokenVO)) {
                ((BlogPageStaticSitePlugin) staticSite).cachePublicPage(request, realHtmlStr);
            }
            return realHtmlStr;
        }
        try (BodySaveResponse bodySaveResponse =
                new BodySaveResponse(request, responseConfig, false, staticSite)) {
            bodySaveResponse.renderHtmlStr(realHtmlStr);
        }
        return realHtmlStr;
    }
}
