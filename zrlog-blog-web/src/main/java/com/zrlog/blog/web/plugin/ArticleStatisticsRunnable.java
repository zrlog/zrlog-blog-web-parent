package com.zrlog.blog.web.plugin;

import com.hibegin.common.BaseLockObject;
import com.hibegin.common.util.EnvKit;
import com.hibegin.common.util.LoggerUtil;
import com.hibegin.common.util.StringUtils;
import com.zrlog.business.plugin.RequestInfo;
import com.zrlog.data.repository.LogRepository;
import com.zrlog.plugin.BaseStaticSitePlugin;
import com.zrlog.util.UserAgentUtils;
import jakarta.inject.Inject;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jsoup.Jsoup;
import org.jsoup.select.Elements;

public class ArticleStatisticsRunnable extends BaseLockObject implements Runnable {
    private static final Logger LOGGER = LoggerUtil.getLogger(ArticleStatisticsRunnable.class);

    /** 保留2分钟的，2分钟内不重复记数量 */
    private static final long REMOVE_TIME = 2 * 1000 * 60L;

    private final Supplier<String> webCm;
    private final jakarta.inject.Provider<LogRepository> articles;
    private final List<RequestInfo> requestInfoList =
            Collections.synchronizedList(new ArrayList<>());

    @Inject
    public ArticleStatisticsRunnable(
            Supplier<String> webCm, jakarta.inject.Provider<LogRepository> articles) {
        this.articles = articles;
        this.webCm = Objects.requireNonNull(webCm);
    }

    @Override
    public void run() {
        lock.lock();
        try {
            List<RequestInfo> removeList = new ArrayList<>();
            for (RequestInfo requestInfo : requestInfoList) {
                if (!requestInfo.isDeal()) {
                    if (BaseStaticSitePlugin.STATIC_USER_AGENT.equals(requestInfo.getUserAgent())) {
                        continue;
                    }
                    if (UserAgentUtils.parse(requestInfo.getUserAgent()).isCrawler()) {
                        continue;
                    }
                    LogRepository repository = articles.get();
                    Long id = requestInfo.getArticleId();
                    if (id == null) {
                        id = cachedArticleId(repository, requestInfo.getRequestUri());
                    }
                    if (id != null) {
                        repository.incrementClick(id);
                    }
                    requestInfo.setDeal(true);
                }
                if (System.currentTimeMillis() - requestInfo.getRequestTime() > REMOVE_TIME) {
                    removeList.add(requestInfo);
                }
            }
            requestInfoList.removeAll(removeList);
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Save error", e);
        } finally {
            lock.unlock();
        }
    }

    // 缓存命中时没有文章 DTO，沿用旧版的 URI 解析方式，在统计任务中按 ID 或别名查找公开文章。
    private static Long cachedArticleId(LogRepository repository, String uri) throws SQLException {
        if (uri == null
                || !uri.startsWith("/")
                || !uri.endsWith(".html")
                || uri.length() <= "/.html".length()) {
            return null;
        }
        String key = uri.substring(1, uri.length() - ".html".length());
        String sql = "select logId from log where rubbish=? and privacy=? and ";
        Number id = null;
        if (key.matches("[1-9][0-9]*")) {
            try {
                id =
                        (Number)
                                repository.queryFirstObj(
                                        sql + "logId=?", false, false, Long.parseLong(key));
            } catch (NumberFormatException ignored) {
                // 超出 Long 范围的纯数字仍可能是别名。
            }
        }
        if (id == null) {
            id = (Number) repository.queryFirstObj(sql + "alias=?", false, false, key);
        }
        return id == null ? null : id.longValue();
    }

    private boolean isDisabled() {
        String webCmStr = webCm.get();
        if (StringUtils.isEmpty(webCmStr)) {
            return false;
        }
        Elements select = Jsoup.parse(webCmStr).body().select("plugin[name=statistics]");
        return select.isEmpty();
    }

    public void addTask(RequestInfo requestInfo) {
        if (isDisabled()) {
            return;
        }
        requestInfoList.add(requestInfo);
        if (EnvKit.isFaaSMode()) {
            this.run();
        }
    }
}
