@fixture
Feature: Classpath Fixture Feature

  Scenario: Loaded from classpath
    Given a classpath feature exists
    Then it is indexed into the catalog
