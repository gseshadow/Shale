# P4D directory migration

## Pre-edit inventory

* main.fxml and MainController own search and navigation. UniversalSearchPopup owns debounce, cancellation, keyboard selection and recent terms. SearchController and search.fxml render seven provider groups with shared card factories. SearchService and SuggestionDao use separate full and lightweight providers.
* contacts.fxml and ContactsController use ContactServicePort directory pages, classification filters and ContactCardFactory. ContactViewController owns contact.fxml, structured aggregate editing, related CaseCards, shared links and admin deletion. ContactDetailService currently binds two DAOs.
* organizations.fxml and OrganizationsController query OrganizationDao criteria, aggregate card presentations, type filters and removed records. organization.fxml uses OrganizationController, EditOrganizationDialog and OrganizationAggregateEditor. NewOrganizationController hosts the create editor.
* ApiReadController search, detail and v2 patch routes predate these aggregate commands. ContactServiceAdapter and OrganizationServiceAdapter are the reusable mutation boundary. The P4E picker needs tenant-bound, paginated rows and an authoritative ID recheck. Case Parties overrides remain case-scoped.
* Test impact includes UniversalSearchPopupTest, UniversalSearchNavigationContractTest, SearchSuggestionsTest, ContactDirectoryPhase2CDContractTest, ContactCardCredentialProductionPathTest, ContactCreateWorkflowContractTest, ContactPhase2BViewContractTest, ContactSharedLinksSectionTest, OrganizationCardPresentationTest, both service adapter suites, entity audit and authenticated lifecycle checks. Review definition management separately from ordinary profile changes.
