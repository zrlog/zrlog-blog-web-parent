package com.zrlog.blog.freemarker.template;

import com.zrlog.blog.web.template.ZrLogTemplate;
import com.zrlog.blog.web.template.vo.BasePageInfo;
import com.zrlog.business.plugin.StaticRenderContext;
import freemarker.template.Configuration;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

public class FreemarkerZrLogTemplate implements ZrLogTemplate {
    // Keep only the most recent bundled theme. A concurrent preview cannot change an
    // existing renderer's loader, and no request model is retained in the cache.
    private static volatile Bundled lastBundled;
    private Configuration configuration;
    private final StaticRenderContext batch;

    public FreemarkerZrLogTemplate() {
        this(null);
    }

    public FreemarkerZrLogTemplate(StaticRenderContext batch) {
        this.batch = batch;
    }

    private static Configuration directory(File path) throws IOException {
        var config = new Configuration(Configuration.DEFAULT_INCOMPATIBLE_IMPROVEMENTS);
        config.setDirectoryForTemplateLoading(path);
        return config;
    }

    private static final class Directories {
        private final Map<File, Configuration> loaders = new HashMap<>();

        synchronized Configuration load(File directory) throws IOException {
            File key = directory.getAbsoluteFile();
            Configuration config = loaders.get(key);
            if (config == null) {
                config = directory(key);
                // Revalidate on the next export, not halfway through the current one.
                config.setTemplateUpdateDelayMilliseconds(Long.MAX_VALUE);
                loaders.put(key, config);
            }
            return config;
        }
    }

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
        configuration =
                batch == null
                        ? directory(path)
                        : batch.resource(Directories.class, Directories::new).load(path);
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
