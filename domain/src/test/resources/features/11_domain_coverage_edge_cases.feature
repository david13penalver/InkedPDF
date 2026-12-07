Feature: Spec 11) Domain Use Case Orchestration & Quality Gate Edge Cases

  Scenario: Full annotation and undo/redo lifecycle across highlights and ink
    Given an open domain PDF annotation session
    When I add a yellow highlight, recolor it to green, and draw an ink stroke
    And I undo all three annotation operations and redo two of them
    Then the PDF page contains only the green highlight annotation

  Scenario: Save conflict detection and overwrite recovery
    Given a modified PDF session whose backing file was updated externally
    When I save the document normally and then confirm overwrite recovery
    Then the first save reports ConflictDetected and the recovery save succeeds

  Scenario: Mixed scientific layout orchestration through domain use cases
    Given a scientific paper page with a single-column abstract, two-column body, and full-width figure
    When I compute auto-crop bounds and Smart Column Flow reading panels through domain use cases
    Then auto-crop bounds are auto-detected and panels preserve reading order across columns and figures
