Feature: Smart Column Flow readability mode edge cases (Spec 09)

  Scenario: Single-column abstract followed by two-column prose and full-width table stays intact
    Given a two-column scientific page with a full-width abstract, two-column prose, and a bottom spanning table
    When panels are planned for portrait 1860 by 2480
    Then the first panel is FULL_WIDTH covering the abstract
    And all LEFT_COLUMN body panels precede all RIGHT_COLUMN body panels
    And the last panel is FULL_WIDTH covering the spanning table

  Scenario: Purely visual full-width graphic with no text across gutter produces a full-width panel
    Given a two-column page with prose above and below a purely graphical figure from y 240 to 360
    When panels are planned for portrait 1860 by 2480
    Then the planned panel kinds are LEFT_COLUMN, RIGHT_COLUMN, FULL_WIDTH, LEFT_COLUMN, RIGHT_COLUMN
    And panel index 2 spans full page width and covers y 240 to 360
