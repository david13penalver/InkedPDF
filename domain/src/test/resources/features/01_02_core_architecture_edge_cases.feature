Feature: Core architecture, coordinate transforms, history, and document open edge cases (Specs 01-02)

  Scenario: Coordinate round-trip remains invariant across extreme zoom, pan clamping, and crop toggles
    Given a scientific page of width 612.0 pt and height 792.0 pt
    And a viewport of 1404 by 1872 pixels
    When I toggle auto-crop to true with crop rect 54.0, 60.0, 558.0, 732.0
    And I set user zoom to 5.0 with pan offset 99999.0, -99999.0
    Then mapping PDF point 300.0, 410.0 to screen and back produces 300.0, 410.0 within 0.01 pt
    When I toggle auto-crop to false and reset zoom to 1.0
    Then mapping PDF point 300.0, 410.0 to screen and back produces 300.0, 410.0 within 0.01 pt

  Scenario: AnnotationHistory evicts oldest entry at max capacity, remaps IDs, and clears redo on new edit
    Given an annotation history with max capacity 2
    When I record 3 highlight additions "h1", "h2", "h3"
    And I remap annotation id "h3" to "h3_recreated"
    And I undo 1 time
    Then the popped undo highlight has id "h3_recreated"
    And redo is available
    When I record a new highlight addition "h4"
    Then redo is no longer available
    When I undo all remaining commands
    Then total undone commands equals 2

  Scenario: Reopening a document with an out-of-bounds persisted page index clamps to last valid page
    Given a PDF document with 5 pages
    And persisted reading state has last page index 42 and autoCropEnabled false
    When I open the document with defaultAutoCrop true
    Then the opened initial page index is 4
    And the opened autoCropEnabled is false
