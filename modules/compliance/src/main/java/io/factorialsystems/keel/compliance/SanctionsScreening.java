package io.factorialsystems.keel.compliance;

/** Sanctions / PEP screening of a party against a provider-supplied list. */
public interface SanctionsScreening {
  ScreeningResult check(String partyName);
}
