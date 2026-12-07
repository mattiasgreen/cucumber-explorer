Feature: Loan Application
  Medium-complexity workflow showing single vs. joint applicants and step-level parameter activation.

  Background:
    Given the loan origination API is ready

  Scenario: Single applicant mortgage application
    Given the primary applicant has an active profile
    When the primary applicant submits a loan application for 2500000 SEK
    And an automated credit check completes for the primary applicant
    Then the loan application enters underwriting review

  @joint-application
  Scenario: Joint mortgage application requiring spouse co-signature
    Given the primary applicant has an active profile
    When the primary applicant submits a joint loan application for 4200000 SEK
    And an automated credit check completes for the primary applicant
    And a co-signature invitation is sent to the spouse
    And the spouse signs the joint loan agreement
    And an automated credit check completes for the spouse
    Then the joint loan application is approved for disbursement
