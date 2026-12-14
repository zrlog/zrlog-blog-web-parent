package com.zrlog.blog.freemarker.template;

import com.zrlog.blog.web.template.ZrLogTemplate;
import com.zrlog.blog.web.template.vo.BasePageInfo;
import freemarker.template.Configuration;
import java.io.File;
import java.io.StringWriter;

public class FreemarkerZrLogTemplate implements ZrLogTemplate {
    // Keep only the most recent bundled theme. A concurrent preview cannot change an
    // existing renderer's loader, and no request model is retained in the cache.
    private static volatile Bundled lastBundled;
    private Configuration configuration;

    private static final class Bundled {
        private final String path;
        private final Configuration configuration;

        private Bundled(String path) {
            this.path = path;
            configuration = new Configuration(Configuration.DEFAULT_INCOMPATIBLE_IMPROVEMENTS);
            configuration.setClassForTemplateLoading(FreemarkerZrLogTemplate.class, path);
        }
    }

    @Override
    public void init(File path) throws Exception {
        // Files can be replaced in place during a theme upgrade or local development.
        var local = new Configuration(Configuration.DEFAULT_INCOMPATIBLE_IMPROVEMENTS);
        local.setDirectoryForTemplateLoading(path);
        configuration = local;
    }

    @Override
    public String render(String page, BasePageInfo pageInfo) throws Exception {
        var output = new StringWriter();
        configuration.getTemplate(page + ".ftl").process(pageInfo, output);
        return output.toString();
    }

    @Override
    public void initClassTemplate(String template) {
        var bundled = lastBundled;
        if (bundled == null || !bundled.path.equals(template)) {
            bundled = new Bundled(template);
            lastBundled = bundled;
        }
        configuration = bundled.configuration;
    }
}
