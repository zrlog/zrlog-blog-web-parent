package com.zrlog.test.web.controller.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.hibegin.common.dao.dto.PageData;
import com.hibegin.http.server.api.HttpRequest;
import com.hibegin.http.server.web.Controller;
import com.zrlog.blog.business.rest.response.ApiStandardResponse;
import com.zrlog.blog.web.controller.api.BlogApiArticleController;
import com.zrlog.blog.web.di.BlogComponent;
import com.zrlog.data.dto.ArticleBasicDTO;
import com.zrlog.data.dto.ArticleDetailDTO;
import com.zrlog.data.dto.VisitorCommentDTO;
import com.zrlog.test.support.InMemoryBlogDatabase;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class BlogApiArticleControllerDatabaseTest {

    private static void seedArticles(InMemoryBlogDatabase database) throws Exception {
        database.insertArticle(
                1,
                "previous-post",
                "Previous Post",
                "Previous content",
                "history",
                "2026-06-01 10:00:00",
                false,
                false);
        database.insertArticle(
                2,
                "hello-world",
                "Hello World",
                "Hello world body",
                "java,zrlog",
                "2026-06-02 10:00:00",
                false,
                false);
        database.insertArticle(
                3,
                "java-post",
                "Java Post",
                "Java content",
                "java",
                "2026-06-03 10:00:00",
                false,
                false);
    }

    private static void setControllerRequest(Controller controller, HttpRequest request)
            throws Exception {
        Field field = Controller.class.getDeclaredField("request");
        field.setAccessible(true);
        field.set(controller, request);
    }

    private static HttpRequest request(Map<String, String> params) {
        Map<String, String[]> paramMap = new HashMap<>();
        params.forEach((key, value) -> paramMap.put(key, new String[] {value}));
        return (HttpRequest)
                Proxy.newProxyInstance(
                        BlogApiArticleControllerDatabaseTest.class.getClassLoader(),
                        new Class[] {HttpRequest.class},
                        (proxy, method, args) -> {
                            if ("getContextPath".equals(method.getName())) {
                                return "/blog";
                            }
                            if ("getHeader".equals(method.getName()) && "Host".equals(args[0])) {
                                return "request.example.com";
                            }
                            if ("getHeaderMap".equals(method.getName())) {
                                return Collections.singletonMap("Host", "request.example.com");
                            }
                            if ("getParamMap".equals(method.getName())
                                    || "decodeParamMap".equals(method.getName())) {
                                return paramMap;
                            }
                            if ("getParaToStr".equals(method.getName())) {
                                String value = params.get(args[0].toString());
                                if (args.length > 1) {
                                    return value == null ? args[1].toString() : value;
                                }
                                return value;
                            }
                            if ("getParaToInt".equals(method.getName())) {
                                String value = params.get(args[0].toString());
                                if (value == null) {
                                    return args.length > 1 ? args[1] : null;
                                }
                                return Integer.parseInt(value);
                            }
                            if ("getParaToBool".equals(method.getName())) {
                                String value = params.get(args[0].toString());
                                if (value == null) {
                                    return args.length > 1 ? args[1] : false;
                                }
                                return Boolean.parseBoolean(value);
                            }
                            if ("toString".equals(method.getName())) {
                                return "HttpRequestProxy";
                            }
                            return null;
                        });
    }

    @Test
    public void linksFollowLivePublicContentAndRespectSitePaths() throws Exception {
        try (var database = InMemoryBlogDatabase.open()) {
            seedArticles(database);
            database.insertArticle(
                    4,
                    "draft",
                    "Draft",
                    "<a href='hello-world'>source</a>",
                    "java",
                    "2026-06-04 00:00:00",
                    true,
                    false);
            database.insertArticle(
                    5,
                    "private",
                    "Secret",
                    "<a href='hello-world'>source</a>",
                    "java",
                    "2026-06-05 00:00:00",
                    false,
                    true);
            database.insertArticle(
                    6,
                    "incoming",
                    "Backlink",
                    "<a href='https://blog.example.com/blog/hello-world.html?v=1#x'>source</a>",
                    "java",
                    "2026-06-06 00:00:00",
                    false,
                    false);
            database.update(
                    "update log set content=? where logId=2",
                    "<a href='/blog/1'>id</a><a href='previous-post'>alias</a><a href='2'>self</a>"
                            + "<a href='draft'>draft</a><a href='private'>private</a>"
                            + "<a href='https://other.example/blog/java-post'>other</a>"
                            + "<code><a href='java-post'>example</a></code><a href='/java-post'>outside</a>");
            database.update(
                    "update log set content=? where logId=3",
                    "<pre><a href='hello-world'>example</a></pre><a href='//elsewhere.example/blog/2'>external</a>");
            var controller = database.component(BlogComponent.class).articleApi();
            setControllerRequest(controller, request(Map.of("id", "hello-world")));
            var graph = controller.links().getData();
            assertEquals(1, graph.outgoing.size());
            assertEquals("/blog/previous-post", graph.outgoing.get(0).url);
            assertEquals(1, graph.backlinks.size());
            assertEquals(6, graph.backlinks.get(0).logId);
            assertEquals(1, graph.related.size());
            assertEquals(3, graph.related.get(0).logId);

            database.update(
                    "update log set title='New title',alias='renamed',version=version+1 where logId=1");
            database.putWebsite("generator_html_status", true);
            database.cacheService().refreshInitData();
            var changed = controller.links().getData();
            assertEquals("New title", changed.outgoing.get(0).title);
            assertEquals("/blog/renamed.html", changed.outgoing.get(0).url);
            database.update("update log set privacy=true where logId=6");
            database.update("delete from log where logId=1");
            assertEquals(List.of(), controller.links().getData().outgoing);
            assertEquals(List.of(), controller.links().getData().backlinks);
            for (String id : List.of("private", "draft", "6", "1", "")) {
                setControllerRequest(controller, request(Map.of("id", id)));
                assertEquals(null, controller.links().getData());
            }
        }
    }

    @Test
    public void linksCrossPageBoundariesAndRefreshPublishedRevisions() throws Exception {
        try (var database = InMemoryBlogDatabase.open()) {
            seedArticles(database);
            for (int i = 4; i <= 520; i++) {
                database.insertArticle(
                        i,
                        "post-" + i,
                        "Post " + i,
                        "body",
                        "JAVA",
                        "2026-06-04 00:00:00",
                        false,
                        false);
            }
            database.update("update log set content=? where logId=1", "<a href='2'>target</a>");
            var controller = database.component(BlogComponent.class).articleApi();
            setControllerRequest(controller, request(Map.of("id", "2")));
            var first = controller.links().getData();
            assertEquals(20, first.related.size());
            assertEquals(520, first.related.get(0).logId);
            assertEquals(1, first.backlinks.get(0).logId);
            database.update("update log set content='removed',version=version+1 where logId=1");
            database.update(
                    "update log set content=?,version=version+1 where logId=519",
                    "<a href='hello-world'>updated</a>");
            database.update("update log set rubbish=true where logId=520");
            var second = controller.links().getData();
            assertEquals(1, second.backlinks.size());
            assertEquals(519, second.backlinks.get(0).logId);
            assertEquals(518, second.related.get(0).logId);
        }
    }

    @Test
    public void shouldServeArticleApisThroughRealDatabase() throws Exception {
        try (InMemoryBlogDatabase database = InMemoryBlogDatabase.open()) {
            seedArticles(database);
            database.insertComment(1, 2, "api comment");
            BlogApiArticleController controller =
                    database.component(BlogComponent.class).articleApi();

            setControllerRequest(controller, request(Map.of("id", "hello-world")));
            ApiStandardResponse<ArticleDetailDTO> detail = controller.detail();

            assertEquals(Long.valueOf(2), detail.getData().getId());
            assertEquals("hello-world", detail.getData().getAlias());
            assertEquals("api comment", detail.getData().getComments().get(0).getUserComment());

            setControllerRequest(
                    controller, request(Map.of("key", "Java", "page", "1", "size", "10")));
            ApiStandardResponse<PageData<ArticleBasicDTO>> page = controller.index();

            assertEquals(1L, page.getData().getTotalElements());
            assertEquals("java-post", page.getData().getRows().get(0).getAlias());
            assertFalse(page.getData().getRows().get(0).getTags().isEmpty());

            database.update("update log set sticky=? where logId=?", 1, 1);
            setControllerRequest(controller, request(Map.of("page", "1", "size", "10")));
            ApiStandardResponse<PageData<ArticleBasicDTO>> homePage = controller.index();
            setControllerRequest(
                    controller, request(Map.of("feed", "true", "page", "1", "size", "10")));
            ApiStandardResponse<PageData<ArticleBasicDTO>> feedPage = controller.index();

            assertEquals("previous-post", homePage.getData().getRows().get(0).getAlias());
            assertEquals("java-post", feedPage.getData().getRows().get(0).getAlias());

            setControllerRequest(controller, request(Map.of("id", "2")));
            ApiStandardResponse<List<VisitorCommentDTO>> comments = controller.comment();

            assertEquals(1, comments.getData().size());
            assertEquals("api comment", comments.getData().get(0).getUserComment());
            assertEquals("reader", comments.getData().get(0).getUserName());
            assertFalse(comments.getData().get(0).getGravatarId().isEmpty());
        }
    }
}
