package com.zrlog.blog.freemarker.template;

import static org.junit.Assert.assertEquals;

import com.zrlog.blog.web.template.vo.BasePageInfo;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class FreemarkerZrLogTemplateTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private BasePageInfo model(String title) {
        var page = new BasePageInfo();
        page.setTitle(title);
        return page;
    }

    @Test
    public void interleavedThemeSelectionKeepsEachLoaderAndSeesDiskChanges() throws Exception {
        var first = folder.newFolder();
        var second = folder.newFolder();
        var file = first.toPath().resolve("detail.ftl");
        Files.writeString(file, "one ${title}");
        Files.writeString(second.toPath().resolve("detail.ftl"), "two ${title}");
        var visitor = new FreemarkerZrLogTemplate();
        var preview = new FreemarkerZrLogTemplate();
        visitor.init(first);
        preview.init(second);
        assertEquals("one public", visitor.render("detail", model("public")));
        assertEquals("two draft", preview.render("detail", model("draft")));
        Files.writeString(file, "new ${title}");
        var next = new FreemarkerZrLogTemplate();
        next.init(first);
        assertEquals("new public", next.render("detail", model("public")));
        assertEquals("two draft", preview.render("detail", model("draft")));
    }

    @Test
    public void bundledThemesDoNotShareIncludesOrModels() throws Exception {
        var visitor = new FreemarkerZrLogTemplate();
        visitor.initClassTemplate("/reader");
        var another = new FreemarkerZrLogTemplate();
        another.initClassTemplate("/reader");
        var preview = new FreemarkerZrLogTemplate();
        preview.initClassTemplate("/preview");
        assertEquals("reader A", visitor.render("detail", model("A")).trim());
        assertEquals("preview B", preview.render("detail", model("B")).trim());
        assertEquals("reader C", another.render("detail", model("C")).trim());
    }
}
