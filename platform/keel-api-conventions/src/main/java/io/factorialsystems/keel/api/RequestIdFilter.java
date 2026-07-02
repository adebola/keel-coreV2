package io.factorialsystems.keel.api;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/** Ensures every request carries a request id, propagated into logs and traces. ADR-0006. */
@Component
public class RequestIdFilter implements Filter {
  public static final String HEADER = "X-Request-Id";
  public static final String MDC_KEY = "request_id";

  @Override
  public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
      throws IOException, ServletException {
    var http = (HttpServletRequest) req;
    var id = http.getHeader(HEADER);

    if (id == null || id.isBlank()) {
      id = UUID.randomUUID().toString();
    }

    MDC.put(MDC_KEY, id);
    ((HttpServletResponse) res).setHeader(HEADER, id);

    try {
      chain.doFilter(req, res);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }
}
