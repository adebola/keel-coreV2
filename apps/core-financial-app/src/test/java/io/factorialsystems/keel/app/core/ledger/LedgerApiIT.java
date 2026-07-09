package io.factorialsystems.keel.app.core.ledger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.factorialsystems.keel.app.core.AbstractLedgerIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * HTTP contract for /v1/ledger (FR-2.11): scopes enforced, Idempotency-Key required on writes,
 * canonical §E codes on the RFC 7807 body, queries never mutate.
 */
@AutoConfigureMockMvc
class LedgerApiIT extends AbstractLedgerIT {

  @Autowired MockMvc mvc;

  private static JwtRequestPostProcessor token(String... scopes) {
    JwtRequestPostProcessor jwt =
        jwt().jwt(j -> j.issuer("https://kc.example/realms/it-tenant").subject("ops@keel"));
    if (scopes.length > 0) {
      jwt =
          jwt.authorities(
              java.util.Arrays.stream(scopes)
                  .map(
                      s ->
                          (org.springframework.security.core.GrantedAuthority)
                              new SimpleGrantedAuthority("SCOPE_" + s))
                  .toList());
    }
    return jwt;
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private String openAccount(String normalSide) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/v1/ledger/accounts")
                    .with(token("ledger:write"))
                    .header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"displayNumber":"DN-%s","classification":"deposit",
                         "assetCode":"NGN","normalSide":"%s"}
                        """
                            .formatted(UUID.randomUUID(), normalSide)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.state").value("OPEN"))
            .andReturn();
    return JsonPath.read(result.getResponse().getContentAsString(), "$.accountId");
  }

  @Test
  void fullJourneyOverHttp() throws Exception {
    String cash = openAccount("DEBIT");
    String deposit = openAccount("CREDIT");

    // Post a funding journal.
    MvcResult posted =
        mvc.perform(
                post("/v1/ledger/journals")
                    .with(token("ledger:post"))
                    .header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"description":"fund","postings":[
                          {"accountId":"%s","direction":"DEBIT","amountMinor":100000,"assetCode":"NGN"},
                          {"accountId":"%s","direction":"CREDIT","amountMinor":100000,"assetCode":"NGN"}]}
                        """
                            .formatted(cash, deposit)))
            .andExpect(status().isCreated())
            .andReturn();
    String journalId = JsonPath.read(posted.getResponse().getContentAsString(), "$.journalId");

    // Balance reflects it.
    mvc.perform(get("/v1/ledger/accounts/{id}/balance", deposit).with(token("ledger:read")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postedMinor").value(100000))
        .andExpect(jsonPath("$.availableMinor").value(100000));

    // Statement carries the running balance.
    mvc.perform(get("/v1/ledger/accounts/{id}/statement", deposit).with(token("ledger:read")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].balanceAfterMinor").value(100000))
        .andExpect(jsonPath("$.items[0].sequence").value(1));

    // Place and capture a hold.
    MvcResult held =
        mvc.perform(
                post("/v1/ledger/holds")
                    .with(token("ledger:post"))
                    .header("Idempotency-Key", key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"accountId":"%s","amountMinor":30000,"assetCode":"NGN","reason":"auth"}
                        """
                            .formatted(deposit)))
            .andExpect(status().isCreated())
            .andReturn();
    String holdId = JsonPath.read(held.getResponse().getContentAsString(), "$.holdId");
    mvc.perform(
            post("/v1/ledger/holds/{id}/capture", holdId)
                .with(token("ledger:post"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"counterpartyAccountId\":\"%s\"}".formatted(cash)))
        .andExpect(status().isCreated());

    // Reverse the funding journal with the elevated scope; actor comes from the token.
    mvc.perform(
            post("/v1/ledger/journals/{id}/reverse", journalId)
                .with(token("ledger:reverse"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"unwind\"}"))
        .andExpect(status().isCreated());

    // Journal view shows the linkage.
    mvc.perform(get("/v1/ledger/journals/{id}", journalId).with(token("ledger:read")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reversedBy").isNotEmpty());
  }

  @Test
  void invariantViolationsReturnStableCodes() throws Exception {
    String cash = openAccount("DEBIT");
    String deposit = openAccount("CREDIT");

    // Unbalanced -> 422 journal_unbalanced.
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:post"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"postings":[
                      {"accountId":"%s","direction":"DEBIT","amountMinor":100,"assetCode":"NGN"},
                      {"accountId":"%s","direction":"CREDIT","amountMinor":99,"assetCode":"NGN"}]}
                    """
                        .formatted(cash, deposit)))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("journal_unbalanced"));

    // Overdraw on empty account -> 409 overdraft_not_permitted.
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:post"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"postings":[
                      {"accountId":"%s","direction":"DEBIT","amountMinor":100,"assetCode":"NGN"},
                      {"accountId":"%s","direction":"CREDIT","amountMinor":100,"assetCode":"NGN"}]}
                    """
                        .formatted(deposit, cash)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("overdraft_not_permitted"));

    // Reversing a non-existent journal -> 404 journal_not_found.
    mvc.perform(
            post("/v1/ledger/journals/{id}/reverse", UUID.randomUUID())
                .with(token("ledger:reverse"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("journal_not_found"));

    // Reused key with a different body -> 409 idempotency_conflict.
    String sharedKey = key();
    String journal =
        """
        {"postings":[
          {"accountId":"%s","direction":"DEBIT","amountMinor":%d,"assetCode":"NGN"},
          {"accountId":"%s","direction":"CREDIT","amountMinor":%d,"assetCode":"NGN"}]}
        """;
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:post"))
                .header("Idempotency-Key", sharedKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(journal.formatted(cash, 500, deposit, 500)))
        .andExpect(status().isCreated());
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:post"))
                .header("Idempotency-Key", sharedKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(journal.formatted(cash, 900, deposit, 900)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("idempotency_conflict"));
  }

  @Test
  void authorisationIsEnforcedPerScope() throws Exception {
    // No token -> 401.
    mvc.perform(get("/v1/ledger/accounts/{id}", UUID.randomUUID()))
        .andExpect(status().isUnauthorized());
    // Wrong scope -> 403. The body is valid so authorization is the failing concern
    // (bean validation binds - and would 400 - before @PreAuthorize runs).
    String validJournal =
        """
        {"postings":[
          {"accountId":"%s","direction":"DEBIT","amountMinor":1,"assetCode":"NGN"},
          {"accountId":"%s","direction":"CREDIT","amountMinor":1,"assetCode":"NGN"}]}
        """
            .formatted(UUID.randomUUID(), UUID.randomUUID());
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:read"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content(validJournal))
        .andExpect(status().isForbidden());
    // Reversal needs the elevated scope, ledger:post is not enough.
    mvc.perform(
            post("/v1/ledger/journals/{id}/reverse", UUID.randomUUID())
                .with(token("ledger:post"))
                .header("Idempotency-Key", key())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"x\"}"))
        .andExpect(status().isForbidden());
    // Missing Idempotency-Key -> 400 problem detail.
    mvc.perform(
            post("/v1/ledger/journals")
                .with(token("ledger:post"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"postings\":[]}"))
        .andExpect(status().isBadRequest());
    // Unknown account on a read -> plain 404.
    mvc.perform(get("/v1/ledger/accounts/{id}", UUID.randomUUID()).with(token("ledger:read")))
        .andExpect(status().isNotFound());
  }
}
