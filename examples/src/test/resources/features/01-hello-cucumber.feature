Feature: Hello Cucumber
  Minimal baseline feature with no special identities or complex tables.

  Scenario: Basic greeting workflow
    Given the greeting service is reachable
    When a greeting is requested for "World"
    Then the greeting response contains "Hello, World"

  Scenario Outline: Personalized greetings
    Given the greeting service is reachable
    When a greeting is requested for "<name>" in language "<lang>"
    Then the greeting response contains "<expected>"

    Examples:
      | name    | lang | expected       |
      | Mattias | en   | Hello, Mattias |
      | Astrid  | sv   | Hej, Astrid    |
