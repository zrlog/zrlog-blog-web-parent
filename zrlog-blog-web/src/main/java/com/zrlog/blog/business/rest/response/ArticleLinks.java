package com.zrlog.blog.business.rest.response;

import java.util.List;

public final class ArticleLinks {
    public final List<Link> outgoing;
    public final List<Link> backlinks;
    public final List<Link> related;

    public ArticleLinks() {
        this(List.of(), List.of(), List.of());
    }

    public ArticleLinks(List<Link> outgoing, List<Link> backlinks, List<Link> related) {
        this.outgoing = List.copyOf(outgoing);
        this.backlinks = List.copyOf(backlinks);
        this.related = List.copyOf(related);
    }

    public static final class Link {
        public final long logId;
        public final String title;
        public final String url;

        public Link() {
            this(0, "", "");
        }

        public Link(long logId, String title, String url) {
            this.logId = logId;
            this.title = title;
            this.url = url;
        }
    }
}
