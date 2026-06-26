package io.factorialsystems.keel.api;

import java.util.List;

/** Cursor-based page. Never offset pagination over an append-only log. ADR-0006. */
public record PageResponse<T>(List<T> items, String nextCursor, boolean hasMore) {}
