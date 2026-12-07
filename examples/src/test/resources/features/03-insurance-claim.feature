Feature: Family Insurance Claim & Reimbursement
  Complex multi-actor workflow with a variable number of household children in a DataTable and a DocString receipt summary.

  Background:
    Given the claims platform is available

  @household @reimbursement
  Scenario: Family travel disruption claim with 3 children
    Given the policyholder has an active family travel policy
    And the household includes the following insured children:
      | name  | age | relation |
      | Alice | 8   | daughter |
      | Bob   | 5   | son      |
      | Clara | 2   | daughter |
    When the policyholder files a delayed-baggage claim for all household members
    And support requests receipts for the claim
    And the policyholder uploads receipts totaling 6400 SEK with summary:
      """
      Flight SK104 delayed baggage replacement essentials for 3 children
      Receipts: winter jackets (3600 SEK), toiletries (900 SEK), footwear (1900 SEK)
      """
    And the spouse co-signs the family reimbursement declaration
    And claims operations approves the reimbursement payout
    Then the reimbursement ledger shows a completed payout of 6400 SEK

  @household @reimbursement
  Scenario: Single-child medical expense claim
    Given the policyholder has an active family travel policy
    And the household includes the following insured children:
      | name  | age | relation |
      | Lucas | 11  | son      |
    When the policyholder files a medical expense claim for all household members
    And the policyholder uploads receipts totaling 1850 SEK with summary:
      """
      Urgent pediatric clinic visit and prescription medication for Lucas
      """
    And claims operations approves the reimbursement payout
    Then the reimbursement ledger shows a completed payout of 1850 SEK
