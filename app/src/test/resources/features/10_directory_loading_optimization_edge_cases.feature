Feature: Directory loading optimization and in-memory folder caching (Spec 10)

  Scenario: Toggling sort order re-orders loaded PDFs while keeping folders first with zero extra storage queries
    Given a synced root folder with 2 subfolders and 2 PDFs
    When I open the root folder
    Then storage listEntries was called 1 time
    And the visible entry names are "AlphaDir", "ZetaDir", "a_paper.pdf", "b_paper.pdf"
    When I toggle the library sort order
    Then storage listEntries was still called 1 time
    And the visible entry names are "AlphaDir", "ZetaDir", "b_paper.pdf", "a_paper.pdf"

  Scenario: Navigating back to a cached folder shows entries immediately without loading state then applies background sync updates
    Given a synced root folder with 2 subfolders and 2 PDFs
    And a subfolder "AlphaDir" under the root folder
    When I open the root folder and then open subfolder "AlphaDir"
    And a newly synced PDF "c_newest.pdf" is added to the root folder while refresh is pending
    And I navigate up to the root folder
    Then loading indicator is false immediately
    And the visible entry names are "AlphaDir", "ZetaDir", "a_paper.pdf", "b_paper.pdf"
    When the background folder refresh completes
    Then the visible entry names are "AlphaDir", "ZetaDir", "a_paper.pdf", "b_paper.pdf", "c_newest.pdf"
