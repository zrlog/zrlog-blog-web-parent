package com.zrlog.blog.business.service;

import com.hibegin.http.server.api.HttpRequest;
import com.zrlog.blog.business.rest.response.ArticleLinks;
import com.zrlog.blog.business.rest.response.ArticleLinks.Link;
import com.zrlog.blog.web.util.WebTools;
import com.zrlog.common.Constants;
import com.zrlog.data.dto.ArticleBasicDTO;
import com.zrlog.data.repository.LogRepository;
import java.net.URI;
import java.sql.SQLException;
import java.util.*;
import org.jsoup.Jsoup;

/** On-demand reader projection. Never includes draft snapshots, raw HTML or author metadata. */
final class PublicArticleLinks {
    private static final int LIMIT = 20;
    private static final int BATCH = 512;
    private static final String PUBLIC =
            " FROM log l JOIN user u ON l.userId=u.userId JOIN type t ON t.typeId=l.typeId"
                    + " WHERE l.rubbish=? AND l.privacy=? ";
    private static final String SOURCE = "SELECT l.logId,l.alias,l.content,l.keywords" + PUBLIC;
    private final HttpRequest request;
    private final String suffix;
    private final String host;
    private final String root;
    private final TargetCache cache;

    // Request-independent targets are useful only for the same site, path and article revision.
    static final class TargetCache {
        private static final int MAX_ARTICLES = 20000;
        private static final int MAX_CHARS = 2000000;
        private final LinkedHashMap<Long, Targets> entries = new LinkedHashMap<>(128, .75f, true);
        private int chars;

        synchronized Set<String> find(ArticleBasicDTO row, String site) {
            Targets item = entries.get(row.getLogId());
            return item != null && item.site.equals(site) && item.version.equals(row.getVersion())
                    ? item.keys
                    : null;
        }

        synchronized void remember(ArticleBasicDTO row, String site, Set<String> keys) {
            if (row.getVersion() == null) return;
            var value = new Targets(row.getVersion(), site, keys);
            if (value.weight > MAX_CHARS) return;
            var previous = entries.put(row.getLogId(), value);
            chars += value.weight - (previous == null ? 0 : previous.weight);
            var oldest = entries.values().iterator();
            while (chars > MAX_CHARS || entries.size() > MAX_ARTICLES) {
                chars -= oldest.next().weight;
                oldest.remove();
            }
        }
    }

    private static final class Targets {
        final Long version;
        final String site;
        final Set<String> keys;
        final int weight;

        Targets(Long version, String site, Set<String> keys) {
            this.version = version;
            this.site = site;
            this.keys = keys;
            int size = 0;
            for (String key : keys) size += key.length() + 32;
            weight = size;
        }
    }

    PublicArticleLinks(HttpRequest request, String host, String suffix, TargetCache cache) {
        this.cache = cache;
        this.request = request;
        this.host = Objects.toString(host, "").trim();
        this.suffix = suffix;
        String context = Objects.toString(request.getContextPath(), "");
        root = (context.endsWith("/") ? context : context + "/") + Constants.getArticleUri();
    }

    private String articleKey(String href) {
        try {
            URI uri = URI.create(href.trim());
            if (uri.isOpaque()
                    || (uri.getScheme() != null
                            && !("http".equalsIgnoreCase(uri.getScheme())
                                    || "https".equalsIgnoreCase(uri.getScheme())))) return null;
            if (uri.getRawAuthority() != null && !host.equalsIgnoreCase(uri.getRawAuthority()))
                return null;
            if (uri.isAbsolute() && uri.getRawAuthority() == null) return null;
            String path = uri.normalize().getPath();
            if (path == null || path.isEmpty()) return null;
            if (path.startsWith("/")) {
                if (!path.startsWith(root)) return null;
                path = path.substring(root.length());
            }
            if (path.endsWith(".html")) path = path.substring(0, path.length() - 5);
            if (path.isBlank() || path.contains("/") || path.contains("\\")) return null;
            return path;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private Set<String> targets(String html) {
        if (html == null || html.isBlank()) return Set.of();
        var document = Jsoup.parseBodyFragment(html);
        document.select("pre,code,template,script,style").remove();
        Set<String> keys = new LinkedHashSet<>();
        for (var anchor : document.select("a[href]")) {
            String key = articleKey(anchor.attr("href"));
            if (key != null) keys.add(key);
        }
        return keys;
    }

    private static boolean references(Set<String> keys, ArticleBasicDTO row) {
        return keys.contains(row.getLogId().toString())
                || (row.getAlias() != null && keys.contains(row.getAlias()));
    }

    private static Set<String> tags(ArticleBasicDTO row) {
        Set<String> tags = new HashSet<>();
        for (String tag : Objects.toString(row.getKeywords(), "").split(",")) {
            if (!tag.isBlank()) tags.add(tag.trim().toLowerCase(Locale.ROOT));
        }
        return tags;
    }

    private Link link(ArticleBasicDTO row) {
        String key = row.getAlias();
        if (key == null || key.isBlank()) key = row.getLogId().toString();
        return new Link(
                row.getLogId(),
                Objects.toString(row.getTitle(), ""),
                WebTools.buildEncodedUrl(request, Constants.getArticleUri() + key + suffix));
    }

    private Map<Long, Set<String>> destinations(
            LogRepository repository, List<ArticleBasicDTO> rows) throws SQLException {
        String site = host + root;
        Map<Long, Set<String>> result = new HashMap<>();
        List<Long> missing = new ArrayList<>();
        for (var row : rows) {
            var keys = cache.find(row, site);
            if (keys == null) missing.add(row.getLogId());
            else result.put(row.getLogId(), keys);
        }
        // Small batches stay within SQLite and WebAPI parameter limits even for a cold site.
        for (int start = 0; start < missing.size(); start += 64) {
            var ids = missing.subList(start, Math.min(start + 64, missing.size()));
            var args = new ArrayList<Object>();
            args.add(false);
            args.add(false);
            args.addAll(ids);
            var bodies =
                    repository.queryList(
                            "SELECT l.logId,l.version,"
                                    + "CASE WHEN lower(l.content) LIKE '%href%' THEN l.content END AS content"
                                    + PUBLIC
                                    + " AND l.logId IN ("
                                    + String.join(",", Collections.nCopies(ids.size(), "?"))
                                    + ")",
                            ArticleBasicDTO.class,
                            args.toArray());
            for (var row : bodies) {
                var keys = targets(row.getContent());
                cache.remember(row, site, keys);
                result.put(row.getLogId(), keys);
            }
        }
        return result;
    }

    ArticleLinks read(LogRepository repository, String id) throws SQLException {
        if (id == null || id.isBlank()) return null;
        ArticleBasicDTO source = null;
        if (id.matches("[0-9]{1,18}")) {
            source =
                    repository.queryOne(
                            SOURCE + " AND l.logId=?",
                            ArticleBasicDTO.class,
                            false,
                            false,
                            Long.parseLong(id));
        }
        if (source == null)
            source =
                    repository.queryOne(
                            SOURCE + " AND l.alias=?", ArticleBasicDTO.class, false, false, id);
        if (source == null) return null;
        var outgoingKeys = targets(source.getContent());
        var sourceTags = tags(source);
        List<Link> outgoing = new ArrayList<>();
        List<Link> backlinks = new ArrayList<>();
        List<Link> related = new ArrayList<>();
        long before = (long) Integer.MAX_VALUE + 1;
        while (true) {
            var rows =
                    repository.queryList(
                            "SELECT l.logId,l.version,l.alias,l.title,l.keywords"
                                    + PUBLIC
                                    + " AND l.logId<? AND l.logId<>? ORDER BY l.logId DESC LIMIT "
                                    + BATCH,
                            ArticleBasicDTO.class,
                            false,
                            false,
                            before,
                            source.getLogId());
            var destinations = destinations(repository, rows);
            for (var row : rows) {
                before = row.getLogId();
                Set<String> keys = destinations.get(before);
                if (keys == null) continue;
                boolean direct = references(outgoingKeys, row);
                boolean reverse = references(keys, source);
                if (direct && outgoing.size() < LIMIT) outgoing.add(link(row));
                if (reverse && backlinks.size() < LIMIT) backlinks.add(link(row));
                if (!direct
                        && !reverse
                        && related.size() < LIMIT
                        && !sourceTags.isEmpty()
                        && !Collections.disjoint(tags(row), sourceTags)) related.add(link(row));
            }
            if (rows.size() < BATCH
                    || (outgoing.size() == LIMIT
                            && backlinks.size() == LIMIT
                            && related.size() == LIMIT)) break;
        }
        return new ArticleLinks(outgoing, backlinks, related);
    }
}
