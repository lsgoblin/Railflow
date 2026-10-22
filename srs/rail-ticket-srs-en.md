# Railway Ticket Booking and Order Management

Software Requirements Specification

**Course:** System Analysis and Design Assignment 1 Part I

**Team:** 李司翰 single member team

**Author and student ID:** 李司翰 2453202

**Version:** 1.0

This specification defines a manageable railway booking prototype with a complete, testable order lifecycle. It incorporates the teaching assistant's feedback by committing to the core booking workflow, scheduling verification explicitly, and deferring waitlisting until the core release passes acceptance.

## Table of contents

<!-- toc -->

<!-- pagebreak -->

## 1 Introduction

### Purpose and motivation

I propose a browser application for railway ticket booking and order management, using the public workflows of China Railway 12306 as its domain reference. This SRS refines the idea submission into requirements for travellers, administrators and the later implementation phase. It specifies what the application must do, the rules governing each order transition, and the evidence needed to accept the release. The central objective is a reliable search, reservation, simulated payment and refund workflow that one student can implement and explain.

Booking involves several linked decisions. A traveller selects a dated service and passenger, reserves limited capacity, and pays within a deadline. An unpaid reservation may expire or be cancelled; a confirmed order may qualify for a refund. Public railway guidance illustrates that refunds depend on time and ticket circumstances [R3]. The project uses this operational structure while publishing simpler prototype rules. Its ten minute reservation window, flat refund fee and predeparture refund cutoff are project decisions, rather than reproductions of current railway policy.

### Users and scope

Travellers will search direct services, maintain synthetic adult passenger profiles, reserve one seat for one passenger, simulate payment, and manage their own orders. Administrators will maintain demonstration services and inspect changes to inventory and orders. The demonstration will contain approximately ten services per day, one seat class, and fares in Chinese yuan. Each dated service sells only its full origin to destination journey. Intermediate station inventory, connections, group bookings, concession fares and ticket changes are outside the release. Real railway reservations, identity verification, banking, tax invoices and station access are also excluded. The official electronic invoicing article [R4] illustrates an additional operational area that is deliberately outside this project.

The application will display each order's status, relevant deadline, permitted actions and timestamped history together. This is the intended interaction focus, and its usefulness remains a hypothesis for evaluation. The student and occasional traveller personas are provisional. Five interviews and a five participant task evaluation were proposed in the idea submission; no completed interview findings or measured usability results are available for this SRS. Requirements derived from these assumptions are therefore paired with explicit validation tasks, rather than presented as research conclusions.

### Feedback and refinement

The teaching assistant praised the presentation format and clear motivation, then advised prioritising key functions because a single developer faces schedule pressure. I retain the focused booking concept and respond by defining a Must release, a conditional Should backlog and a deferred Could backlog. Waitlisting moves outside the committed release. Registration and administration use ordinary framework facilities, and payment is a local simulation. Transaction correctness, understandable states and verification receive time before optional features. This makes the scope decision visible in the roadmap and acceptance criteria.

### Delivery context and reading guide

I am the sole member, 李司翰, student ID 2453202, and will own requirements, modelling, interface design and validation. The proposed implementation is a single Django application with PostgreSQL, server rendered pages and a local payment simulator. These remain design candidates; the observable requirements in this document are the baseline. No LLM or autonomous agent participates in booking decisions or transactions. AI assistance supports preparation and later development under human review.

The remaining sections connect strategy and milestones to testable requirements, models and mockups. They provide the baseline for later design and acceptance.

<!-- pagebreak -->

## 2 Strategic analysis

### Feedback and reflection since the idea

The feedback below is the written teaching assistant feedback supplied by the author. No additional instructor or class comments are attributed to other people.

| Evidence | Reflection | Requirement or delivery response |
| --- | --- | --- |
| Innovative form and clear motivation | Keep order lifecycle explanations central to the user task. | FR06 and FR12 combine status, deadline, next action and history; NFR01 measures understanding. |
| Solo scheduling pressure | One person must implement and verify the whole workflow. | Use framework administration and reserve a verification week plus contingency. |
| Prioritise key functions | Verify reservation and financial state changes before extensions. | FR01 to FR12 are Must; waitlisting is deferred Could work. |
| Author reflection on research | Proposed interviews do not establish user confusion. | Treat personas as assumptions; schedule five participant evaluation. |

### SWOT

| Category | Project specific factors |
| --- | --- |
| Strengths S | S1 A complete order lifecycle supports realistic analysis. S2 Synthetic data and simulated payments permit repeatable exception tests. |
| Weaknesses W | W1 One person owns all disciplines and integration. W2 User needs have not yet been validated through interviews. |
| Opportunities O | O1 Clear state explanations can be evaluated with short tasks. O2 A small dataset makes inventory contention and deadline tests practical. |
| Threats T | T1 Waitlisting and railway policy exceptions can expand scope. T2 Late discovery of concurrency or expiry defects can delay the release. |

### TOWS and business goals

| Strategy | Initiative | Observable goal |
| --- | --- | --- |
| SO Use S1 and S2 with O1 and O2 | Demonstrate success, failed payment, expiry and refund using seeded scenarios. | G1 All core acceptance scenarios AC01 to AC12 pass before release. |
| WO Use O1 to address W2 | Conduct short interviews and evaluate the six screen journey with five participants. | G2 At least four of five complete booking within three minutes and identify status and next action correctly. |
| ST Use S2 against T2 | Verify contested inventory and deadline boundaries before UI refinements. | G3 Zero overselling or duplicate financial effects in AC04, AC05, AC07 and AC08. |
| WT Reduce W1 exposure to T1 | Freeze the Must scope; consider extensions only after acceptance and with spare capacity. | G4 Deliver the SRS and models by the course deadline; keep the later MVP within a proposed 40 hour budget. |

These are project success targets. They are not commercial revenue forecasts or measured outcomes.

<!-- pagebreak -->

## 3 Roadmap and priorities

### MVP scope

**Must:** FR01 to FR12, including account access, one passenger per order, direct service search, atomic reservation, simulated payment, status and history, cancellation, refund, service administration, audit and expiry. Correctness checks and readable error states are part of each item.

**Should:** Additional search sorting, optional profile convenience fields and further visual refinement after accessibility and usability acceptance. These do not change lifecycle rules.

**Could:** Waitlisting for one service and passenger. It needs a separate specification for queue ordering, advance payment, expiry and allocation fairness. It is not required for MVP acceptance. Transfers, live integration and multi passenger orders remain outside scope.

### Current requirements milestone

| Time in Asia Shanghai | Output and exit condition |
| --- | --- |
| 21 October 2026 | Draft feedback response, scope baseline, numbered requirements, models and mockups. |
| 22 October 2026 | Author review against the brief; walk through final seat contention, deadline and duplicate request cases; verify document and model consistency. |
| 23 October 2026 before 19:00 | Submit specification and modelling files to Canvas after the author's final check [R1]. |

### Proposed implementation sequence

Weeks below start after the later design and implementation briefs are issued. They are planning assumptions, not additional course deadlines. Estimates are solo effort budgets, not recorded working hours.

| Milestone | Budget | Exit condition |
| --- | --- | --- |
| Week 1 Foundation | 8 hours | Accounts, passenger data, seeded services and protected administration support AC01, AC02 and AC09. |
| Week 2 Booking slice | 10 hours | Search, review, reservation and simulator form a runnable journey; AC03 to AC05 pass. |
| Week 3 Lifecycle completion | 10 hours | History, cancellation, expiry and refunds support AC06 to AC08, AC10 and AC11. Freeze features at the end of this week. |
| Week 4 Verification and release | 6 hours | Run the complete acceptance set, accessibility review and five participant tasks; correct failures and prepare demonstration evidence. |
| Contingency within the same plan | 6 hours | Absorb integration defects or participant scheduling delays. Total proposed budget is 40 hours. |

At each weekly checkpoint I will compare remaining Must work with remaining hours. If effort exceeds the remaining budget, remove Should work, keep the framework admin UI and retain local simulation. Do not remove transaction, permission or deadline checks. Waitlisting starts only after all Must criteria pass, usability evidence is recorded and at least six unallocated hours remain; otherwise it stays deferred. A later brief or validated user finding may revise this baseline through a recorded scope change.

<!-- pagebreak -->

## 4 Use case and business process modelling

### System boundary and actors

The software boundary includes browser pages, application logic, database persistence, the local payment and refund simulator, and the scheduled expiry mechanism. The simulator has no banking connection. The expiry mechanism is an internal timed process, not a human actor or an independent external service.

Travellers can search publicly; account ownership governs passenger and order actions. Administrators require a separate staff permission and can maintain services and view audit events. Administration does not confer permission to rewrite a traveller's payment result or order status. The course assessor observes seeded demonstrations without a production operator role.

![Figure 1 Major use case interactions](assets/use-cases.png)

Figure 1 covers all human interactions. UC11 is a supporting timed use case invoked internally. Authentication is a precondition for protected interactions; the diagram's associations express access to goals rather than a required execution order.

### Traceability conventions

FR denotes a functional requirement, BR a business rule, NFR a quality requirement, UC a use case, AC an acceptance scenario and UI a mockup. All FR entries are Must. A requirement is satisfied only when its linked scenario passes; the planned checks below are not reported implementation results.

<!-- pagebreak -->

### Use case catalogue

| Use case | Concise description |
| --- | --- |
| UC01 Account access | A visitor registers a unique username and password, signs in, and signs out. Failed authentication reveals no account details; staff access requires staff permission. |
| UC02 Manage passengers | An authenticated traveller creates, edits and deletes their own synthetic adult passenger profiles. Orders retain the passenger snapshot that existed when reserved. |
| UC03 Search services | A visitor selects origin, destination and departure date. The system lists matching active direct services with times, fare and currently available capacity, or explains why no result exists. |
| UC04 Reserve a seat | A signed in traveller reviews a service and owned passenger, then requests one seat. An atomic check creates one pending order and hold, or reports that inventory or input has changed. |
| UC05 Simulate payment | The owner requests a controlled successful or failed payment while the hold is valid. Success confirms the order once; failure preserves the hold until its existing deadline. |
| UC06 View orders | The owner lists and opens their orders to see the journey, price, status, deadline, allowed actions and history. Refreshing recovers the latest committed outcome after a lost response. |
| UC07 Cancel unpaid order | The owner confirms cancellation of a pending order. Cancellation releases its hold once; an already expired or changed order displays its actual state. |
| UC08 Refund confirmed order | The owner previews the project fee and net refund, then confirms before the cutoff. Simulated success refunds and releases capacity atomically; failure keeps the confirmed order. |
| UC09 Maintain services | An administrator creates or edits valid services before the first order exists. Once any order exists, only sale activation can change; historical journey and price data remain stable. |
| UC10 Inspect audit history | An administrator filters events by order or service and reads actor, time, transition and reason. The application provides no event editing or deletion action. |
| UC11 Expire reservations | The internal timer and request handling detect expired unpaid holds. A pending order becomes expired and its capacity is released once; paid or already terminal orders are unaffected. |

### Provisional user needs

A student booking a planned trip needs to compare a direct service and understand when payment is due. An occasional traveller needs clear confirmation and refund consequences. The administrator needs reproducible service and event records for demonstration. These are provisional personas derived from the project concept. Interviews should ask participants to describe their last booking, explain a pending order, and interpret a refund preview before any claim of validated demand is made.

<!-- pagebreak -->

### Functional requirements and acceptance scenarios

| ID and use case | Required behaviour | Acceptance scenario |
| --- | --- | --- |
| FR01 UC01 | The system shall register unique usernames, authenticate users, end sessions on logout and enforce staff permissions. | AC01 A duplicate username is rejected; wrong passwords fail; a traveller cannot open staff pages; logout invalidates the session. |
| FR02 UC02 | The system shall validate and restrict passenger CRUD to the owner and retain order snapshots. | AC02 User B cannot read or change A's passenger; deleting a profile leaves A's existing order snapshot intact. |
| FR03 UC03 | The system shall validate route and date, list matching future active services with fare and availability, and handle empty results. | AC03 A seeded route returns the expected service; identical stations, past dates and missing input show field errors; a sold out result cannot be booked. |
| FR04 UC04 | The system shall reserve one unit atomically, snapshot the fare and journey, and deduplicate repeated submissions. | AC04 Two different users contend for the last seat: exactly one pending order and one hold exist. Repeating the winner's request key returns the same order. |
| FR05 UC05 | The system shall process simulated payment success or failure using server state and an idempotency key. | AC05 Failure leaves the existing deadline; a new attempt can succeed; repeating success creates one payment and one confirmation event; a late success cannot confirm. |
| FR06 UC06 | The system shall list and display only owned orders with current state and immutable transaction history. | AC06 A foreign order URL returns no order data; refreshing after a lost response shows the committed status and a correctly ordered history. |

<!-- pagebreak -->

### Functional requirements continued

| ID and use case | Required behaviour | Acceptance scenario |
| --- | --- | --- |
| FR07 UC07 | The system shall cancel only an owned pending order and release its inventory once. | AC07 Repeated cancellation returns the terminal result without another release; cancellation racing with payment produces only one permitted final outcome. |
| FR08 UC08 | The system shall preview and confirm eligible simulated refunds, preserving the order on failure. | AC08 At departure minus 30 minutes refund is rejected; one second earlier CNY 100 yields fee 10 and refund 90; retry after success never releases twice. |
| FR09 UC09 | The system shall validate services and reject structural edits after the first order. | AC09 Invalid times or capacity fail; after an order exists a fare or capacity edit fails; deactivating sales leaves existing order actions available. |
| FR10 UC10 | The system shall append transactional audit events and permit staff read access. | AC10 A reservation, payment and refund produce actor, timestamp, old/new state and reason events; neither traveller nor staff can edit them through the application. |
| FR11 UC11 | The system shall expire pending holds and recover them after downtime without changing paid orders. | AC11 At the hold deadline payment fails and one release occurs; repeated timer runs do nothing further; restart removes overdue holds before their inventory is sold. |
| FR12 UC03 to UC08 | The system shall explain state, deadline, available actions and actionable errors on each booking page. | AC12 Four of five participants book within three minutes, then identify status and next action correctly; an expired view offers a new search. |

<!-- pagebreak -->

### Business rules and order lifecycle

**BR01 Scope and identity.** Each order belongs to one account, one dated service and one synthetic adult passenger. One seat class is sold for the full route. At most one active order, pending or confirmed, may exist for the same account, passenger test ID and service. A new order after cancellation, expiry or refund is allowed. No national ID format or real identity verification is required.

**BR02 Time and holds.** The server clock is authoritative. Display times use Asia Shanghai and include the date. A service cannot be newly reserved at or after departure. A hold expires at the earlier of creation plus ten minutes and departure. It is valid only while server time is strictly less than that expiry. Browser countdowns are advisory.

**BR03 Inventory.** For each service, capacity equals available units plus valid pending holds plus confirmed orders. Every quantity is nonnegative. Reserve, confirm, cancel, expire and refund must preserve this invariant. Expired holds are reconciled before availability is reported or inventory is allocated. A scheduled sweep runs at least once per minute while the application is running.

**BR04 State transitions.** Payment failure leaves PENDING unchanged. Payment success before expiry moves PENDING to CONFIRMED and converts its hold to a sold unit. Owner cancellation before expiry moves PENDING to CANCELLED. Expiry takes precedence at or after the hold deadline and moves PENDING to EXPIRED. Refund success moves CONFIRMED to REFUNDED. These are the only stored state transitions.

![Figure 2 Order lifecycle](assets/order-lifecycle.png)

Figure 2 uses guards on transitions. CANCELLED, EXPIRED and REFUNDED are terminal. CONFIRMED remains stored after departure, with a derived Departed label and no refund action; journey completion is not a separate workflow in this release.

<!-- pagebreak -->

### Financial rules and data requirements

**BR05 Refund policy.** Only the owner of a confirmed order can request refund. It is eligible strictly before departure minus 30 minutes. The fee is 10 percent of the captured fare, rounded half up to two decimal places; the net refund is the captured fare minus the fee. For CNY 100.00, fee is 10.00 and net is 90.00. The preview states this project policy. Confirmation rechecks status and time; a preview is not an eligibility guarantee.

**BR06 Repeated requests and races.** Reservation and payment submissions carry a unique request key; refund confirmation also carries a key. For the same actor, operation, key and payload, a retry returns the original result. Reusing a key with changed payload is rejected. Failed payment or refund attempts require a new key to try again. A completed retry returns its recorded result even if a deadline has since passed. A first attempt checks time and state atomically. Conflicting operations are serialised: payment versus cancel or expiry, and two refund requests, cannot both apply incompatible effects. Only one success can consume or release a unit.

**BR07 Atomic outcomes.** An order transition, corresponding inventory change, simulated financial result and audit event commit together or none commit. A timeout must not be described as a failed transaction when the outcome is unknown; the page instructs the owner to refresh or retry the same key. A database failure leaves the last committed state intact. No actual funds are collected, transferred or reimbursed.

**BR08 Administration.** Before any order exists, staff can edit the route, date, times, capacity and fare after validation. Once an order exists, those fields and deletion are blocked, even if that order later becomes terminal. Staff may toggle whether new sales are active. Deactivation stops new reservations; existing payment, cancellation and refund rules continue. Service cancellation and bulk refunds are outside scope.

| Record | Required information and constraints |
| --- | --- |
| Account | Unique username, password hash, role and active flag. No plaintext password. |
| Passenger | Owner, display name and synthetic test ID. Nonempty values; test ID unique within the account. Orders use a snapshot. |
| Dated service | Service code, origin, destination, departure and arrival datetimes, fare, capacity and sale active flag. Unique service code plus departure date; distinct stations; arrival after departure; positive fare; positive integer capacity. |
| Order | Unique reference, owner, service, passenger snapshot, captured journey and fare, status, created time and hold expiry. Active passenger booking uniqueness follows BR01. |
| Attempt | Actor, operation, key, payload fingerprint, order, simulated result, amount and time. Keys are unique per actor and operation; a refund cannot exceed captured payment less fee. |
| Audit event | Entity reference, actor or system identity, timestamp, old state, new state, reason and request key. Stable sequence breaks equal timestamp ties. No passwords or full test IDs in logs. |

All monetary values are decimal CNY with two fractional digits. The demo uses synthetic data only. Order snapshots and events remain available for the life of the demonstration dataset; resetting that dataset is a documented development action, not an ordinary staff function.

<!-- pagebreak -->

### Detailed use cases for search and reservation

#### UC03 Search services

**Actor and trigger:** Visitor submits origin, destination and departure date.

**Preconditions:** Demonstration services exist. Authentication is not required.

**Main flow:** 1 The visitor enters search fields. 2 The system validates distinct stations and a date from today through the next 14 days inclusive. 3 It reconciles overdue holds and retrieves matching active services whose departure is still in the future. 4 It displays service code, dated departure and arrival, fare and available capacity, ordered by departure time. 5 The visitor selects a service for review.

**Alternatives:** Invalid fields receive inline errors. No matches produce an empty state with editable filters. A sold out service remains visible with booking disabled. A service that sells out after search is handled by UC04.

**Postcondition:** Results are informational; no seat or fare is reserved.

**Rules and checks:** FR03, BR02 and BR03; AC03. UI01.

#### UC04 Reserve a seat

**Actor and trigger:** Signed in traveller selects Reserve on the review page.

**Preconditions:** Selected passenger belongs to the traveller; the service is active and has not departed. The review shows the applicable fare and project rules.

**Main flow:** 1 The owner reviews journey and passenger. 2 The browser sends a reservation key and reviewed fare. 3 The server checks key reuse, reconciles expired holds and validates ownership, active booking uniqueness, current fare, time and inventory together. 4 It atomically records one pending order, one hold, captured snapshots, expiry and event. 5 It returns the order and payment deadline.

**Alternatives:** Zero availability produces a sold out message without an order. A changed fare returns the new fare for renewed review without reserving. Invalid or foreign passenger input is rejected. A repeated identical key returns the existing result; a different key for an existing active booking points to that order. An uncertain response is recovered by the same key or order list.

**Postcondition:** Success reduces available inventory by one. Failure creates no partial order or hold.

**Rules and checks:** FR04, BR01 to BR04, BR06 and BR07; AC04. UI02 and UI03.

<!-- pagebreak -->

### Detailed use cases for payment and cancellation

#### UC05 Simulate payment

**Actor and trigger:** Order owner selects a success or failure scenario on the payment page and submits.

**Preconditions:** The request is authenticated; the order is owned and pending, subject to an existing idempotent result. No card or bank information is collected.

**Main flow:** 1 The page shows amount, absolute expiry and advisory countdown. 2 The server validates request key and payload, locks the relevant state, and checks current server time. 3 A local successful result records one payment for the captured fare, changes PENDING to CONFIRMED, converts held capacity to sold capacity and appends the event in one commit. 4 The page displays confirmed status and history.

**Alternatives:** A simulated failure records the attempt and preserves PENDING and its original deadline. Another attempt uses a new key. At or after expiry, the system expires and releases the order instead of accepting payment. A cancelled order cannot be paid. A duplicate completed request returns its original outcome; a lost response prompts a refresh.

**Postcondition:** One successful payment exists at most; failure never extends the hold or creates another charge.

**Rules and checks:** FR05, BR02 to BR04, BR06 and BR07; AC05. UI03 and UI04.

#### UC07 Cancel unpaid order

**Actor and trigger:** The owner selects Cancel unpaid order and confirms.

**Preconditions:** An authenticated owner can access the order. Cancellation is offered only for a valid pending order.

**Main flow:** 1 The system explains that the hold will be released with no payment taken. 2 On confirmation it checks current status and deadline atomically. 3 If still pending before expiry, it changes the state to CANCELLED, releases the hold and appends an event. 4 The page offers a new search and displays the terminal state.

**Alternatives:** At or after expiry, UC11 produces EXPIRED rather than CANCELLED. If payment won the race, show CONFIRMED and the refund option when eligible. Repeating a completed cancellation shows CANCELLED with no second release. Database failure preserves the previous committed state.

**Postcondition:** The cancelled order has no hold or payment; inventory is released once.

**Rules and checks:** FR07 and FR11, BR02 to BR04 and BR07; AC07 and AC11. UI03 and UI04.

<!-- pagebreak -->

### Detailed use cases for refunds and administration

#### UC08 Refund confirmed order

**Actor and trigger:** The owner selects Refund, reviews the preview and confirms.

**Preconditions:** The order is owned and confirmed; first time confirmation must occur strictly before departure minus 30 minutes.

**Main flow:** 1 The server returns captured fare, 10 percent fee, net amount and cutoff. 2 The owner confirms with a refund key. 3 The server checks key reuse, status, time and amount. 4 The successful local simulator result, REFUNDED transition, capacity release and event commit atomically. 5 The page displays refunded status, fee, net amount and history.

**Alternatives:** A failed simulation records the failed attempt while retaining CONFIRMED and its sold unit. A new key can retry while eligible. A preview that crosses the cutoff is rejected on confirmation. A duplicate successful key returns its recorded refund, even after the cutoff. A second distinct request after success shows already refunded without another effect.

**Postcondition:** Success releases one sold unit and records one net simulated refund. Failure leaves the booking confirmed.

**Rules and checks:** FR08, BR03 to BR07; AC08. UI05 and UI04.

#### UC09 Maintain services

**Actor and trigger:** Staff opens service administration and saves a service or sales activation change.

**Preconditions:** The account has staff permission.

**Main flow:** 1 Staff enters code, stations, dated times, fare and integer capacity. 2 The system validates all fields and uniqueness. 3 Before any order exists it permits structural changes. After an order exists it permits only sale activation changes. 4 It commits the change and audit event and shows the resulting service and inventory.

**Alternatives:** Traveller access is denied. Invalid arrival times, identical stations, nonpositive fare or capacity, and duplicate dated services show errors. A structural edit racing with the first reservation is serialised so either the edit commits before the order snapshot or the edit is rejected. Deactivation never rewrites existing orders.

**Postcondition:** Valid changes are traceable; captured order history and inventory invariants remain consistent.

**Rules and checks:** FR09 and FR10, BR03, BR07 and BR08; AC09 and AC10. UI06.

<!-- pagebreak -->

### Primary booking process

![Figure 3 Booking activity model](assets/booking-process.png)

Figure 3 is a UML style activity model. Decisions have labelled guards; branches either finish or rejoin an explicit action. Reserve includes one transaction for the order, hold and event. Payment revalidates the deadline independently of the browser countdown. Failure offers a new payment attempt only while the original hold remains valid. A simultaneous cancellation or expiry is resolved using current committed state.

**Normal walkthrough:** Search an available future service, review an owned passenger, reserve one unit, select simulated success, then read the confirmed order and history.

**Exception walkthrough:** Two users select the last unit. One reservation succeeds. The other sees sold out. The winner's failed payment preserves the deadline; when it expires, UC11 releases the unit once and a later search can find it again.

<!-- pagebreak -->

### Refund and expiry processes

![Figure 4 Refund activity model](assets/refund-process.png)

Figure 4 rechecks eligibility at confirmation. A failed simulated refund keeps the confirmed booking and offers a new attempt only if still eligible. The transaction covers refund result, state, capacity release and event. Repeated completed keys return the recorded outcome before applying first attempt eligibility checks.

**Expiry process UC11:** Every minute, and before relevant reads or mutations, inspect pending holds. For each due hold, lock and reread state. If still pending and server time is at or after expiry, change to EXPIRED, release once and append a system event in one transaction. Otherwise do nothing. On restart reconcile due holds before permitting new allocation. No browser page must remain open for expiry to take effect.

**Boundary tests:** At expiry minus one second a payment may succeed; at expiry it must not. At refund cutoff minus one second an initial refund may succeed; at the cutoff it must not. In either race, evaluate the server time inside the protected state change and assert the inventory invariant after both competing requests finish.

<!-- pagebreak -->

## 5 Glossary

| Term | Meaning in this project |
| --- | --- |
| Traveller | Account holder who searches services and manages owned passengers and orders. |
| Passenger | Synthetic adult person named on an order; may differ from the account holder. |
| Dated service | One service code on one departure date with a fixed origin and destination. |
| Direct journey | Travel over the service's full route without transfer or intermediate station sale. |
| Seat class | One category of accommodation; the MVP offers one class only. |
| Capacity | Total saleable units configured for a dated service. No seat map is provided. |
| Availability | Capacity remaining after valid holds and confirmed orders are counted. Search is advisory until reservation commits. |
| Reservation or hold | Temporary claim on one unit attached to a pending order. |
| Pending order | Unpaid order with a hold that can be paid or cancelled before expiry. |
| Confirmed order | Order whose simulated payment succeeded and whose unit is sold. |
| Hold expiry | Server timestamp at which an unpaid hold ceases to be valid. |
| Cancellation | Owner action ending a valid unpaid order and releasing its hold. |
| Refund | Successful simulated reversal of a confirmed booking, less the project fee. |
| Refund cutoff | Departure minus 30 minutes; a new refund is allowed only before this instant. |
| Captured fare | Price stored at reservation and used for payment and refund calculation. |
| Idempotency key | Request identifier allowing a retry to return the same result without repeating its effects. |
| Audit event | Timestamped record of an actor, action, state change and reason. |
| Waitlist | Deferred extension requesting allocation when sold out capacity becomes available. It is absent from the committed MVP. |

The technical meaning of a database transaction is an all or nothing set of changes. In this specification it protects an order transition and its inventory, financial and audit consequences together.

<!-- pagebreak -->

## 6 Supplementary specification

These requirements are release targets. Record the test environment, dataset and results during implementation; no target is asserted to have passed already.

| ID and category | Measurable requirement | Verification |
| --- | --- | --- |
| NFR01 Usability | At least four of five representative participants shall book within three minutes without assistance and correctly state the resulting status and next action. | Use the same seeded booking task, time from search to confirmed view, record completion and answers separately, and obtain consent without collecting identity numbers. FR12 and AC12. |
| NFR02 Accessibility | Core tasks shall work by keyboard at 390 px and 1366 px viewport widths without page level horizontal scrolling. Inputs shall have labels, focus shall remain visible, errors shall be announced, and text contrast shall reach 4.5 to 1. | Keyboard walkthrough, screen reader spot review, contrast check and screenshots of UI01 to UI05. Small table regions may scroll inside their own container. |
| NFR03 Security | All protected requests shall enforce ownership or staff permission on the server. Passwords shall be hashed; mutations shall reject missing or invalid CSRF protection. Sessions shall end on logout. Hosted deployments shall use HTTPS and secure cookies. | AC01, AC02 and AC06 plus direct URL, altered ID and forged mutation tests for every protected endpoint. |
| NFR04 Performance | With 20 concurrent simulated users, search shall have p95 response time at most two seconds and core mutations at most three seconds on a documented local test host. | Use 10 services per day over 15 days and 1 000 historical orders; run 100 warmup and 500 measured requests. Record CPU, RAM, database and exclusions. No national scale claim. |
| NFR05 Reliability | There shall be zero oversold units and zero repeated payment, refund or release effects in the acceptance run. A failed transaction shall leave no partial transition. | Repeat each final seat, cancellation versus payment, expiry versus payment and duplicate refund scenario 50 times; inject an interrupted transaction and inspect state, totals and events. |

<!-- pagebreak -->

### Supplementary specification continued

| ID and category | Measurable requirement | Verification |
| --- | --- | --- |
| NFR06 Recovery | Overdue holds shall be reconciled within 60 seconds while running and before new allocation after restart. Committed orders shall survive application restart. | Stop the application with pending orders, pass their deadlines, restart and run AC11; confirm paid orders remain unchanged. |
| NFR07 Maintainability | Lifecycle rules shall have one authoritative server implementation. One documented command shall run the core rule checks, and one documented process shall load the demonstration dataset. | A fresh checkout walkthrough and review of rules against FR01 to FR12; verify configuration and dependency instructions are sufficient. |
| NFR08 Privacy | Only synthetic passenger data shall be used. Lists and logs shall mask test IDs except the owner's profile editing view. No banking or identity provider requests shall occur. | Inspect pages, event output and network calls using seeded data. Retain only anonymous participant task results with consent. |
| NFR09 Auditability | Each successful mutation shall create an event with actor, time, entity and reason in the same commit; events shall be read only in the application. | AC10 and failure injection checks; filter staff history by order and service and compare transitions to recorded inventory changes. |
| NFR10 Compatibility | The core workflow shall operate in current stable Chrome and Edge with JavaScript enabled. A countdown failure shall not permit a forbidden server transition. | Record browser versions and complete booking, expiry and refund tasks in each; disable the countdown script and rerun deadline checks. |

The product contains no AI component, so model accuracy, inference cost and autonomous tool permissions do not apply to runtime behaviour. Development assistance and its verification are described in Section 10.

<!-- pagebreak -->

## 7 UI mockups

### UI01 Search services

![UI01 Search services](assets/ui01-search.png)

The traveller enters origin, destination and date and compares service code, dated times, price and availability. A sold out row retains its information with its next action disabled. Empty results keep the filters editable; invalid inputs receive field messages. Availability is confirmed when reserving. Covers UC03, FR03 and FR12.

<!-- pagebreak -->

### UI02 Review journey and passenger

![UI02 Review journey and passenger](assets/ui02-review.png)

An authenticated owner selects an owned passenger and reviews the captured price and simplified rules. The action says Reserve one seat and explains when the ten minute hold begins. A missing profile links to passenger management; changed fare or inventory returns an actionable message without creating an order. Covers UC02 and UC04, FR02 and FR04.

<!-- pagebreak -->

### UI03 Pending order and simulated payment

![UI03 Pending order and payment](assets/ui03-payment.png)

Status, absolute expiry, advisory countdown and amount appear together. The demo exposes success and failure scenarios without collecting banking data. Failure preserves the deadline; expiry replaces payment controls with a new search action. A cancellation confirmation explains that the hold will be released. Covers UC05, UC07 and UC11, FR05, FR07 and FR11.

<!-- pagebreak -->

### UI04 Orders and state history

![UI04 Orders and state history](assets/ui04-orders.png)

The owner selects an order from the list to see the journey, status, history and permitted action. Pending offers payment or cancellation; confirmed offers refund only before the cutoff; terminal orders offer a new search. After departure, confirmed orders show Departed with no refund action. Covers UC06 and FR06 and FR12.

<!-- pagebreak -->

### UI05 Refund preview

![UI05 Refund preview](assets/ui05-refund.png)

Before confirmation, show the captured fare, fee, net amount and exact cutoff. Both buttons state their consequence. The server rechecks eligibility on confirmation; a failed simulation keeps the order confirmed and permits a new attempt while eligible. Covers UC08, FR08 and BR05. The mockup shows a CNY 100 example using the project rule.

<!-- pagebreak -->

### UI06 Service administration and audit

![UI06 Service administration](assets/ui06-admin.png)

Staff can maintain valid unsold services and activate or deactivate future sales. A service with any order has read only route, times, fare and capacity; the screen explains why. The audit panel provides read only events and filters. Framework administration is sufficient for the MVP. Covers UC09 and UC10, FR09 and FR10.

These Scheme C screens are static design mockups with synthetic values. Progress, status, deadlines and one primary action guide each core task; SVG sources accompany the PNGs. Narrow-screen stacked cards, keyboard operation and screen-reader behaviour remain implementation requirements under NFR02. Status uses text as well as colour.

<!-- pagebreak -->

## 8 References

The following domain articles inform the operational context and scope. Their annotations are each 30 to 60 words. Public sources were checked on 21 October 2026. The flat 10 percent fee and 30 minute cutoff are this prototype's rules and do not reproduce the articles' complete policies.

**R1 Course brief.** System Analysis and Design Group Project Assignment 1, Part I, 2026 to 2027 first semester, supplied PDF, pages 1 to 3. Local source: `docs/System Analysis & Design Assignment_1.pdf`. Defines the required SRS sections, modelling deliverables, AI reflection and 23 October 2026 at 19:00 deadline.

**R2 Idea baseline and written feedback.** 李司翰, Railway Ticket Booking and Order Management, final English idea submission. Local source: `submission/rail-ticket-idea/rail-ticket-idea-en.docx`. Teaching assistant feedback supplied in the current conversation: presentation format and motivation were praised; solo schedule pressure and feature priorities should be considered. Section 2 maps this feedback to changes.

**R3 Domain article.** China Railway 12306, Ticket refunds at ticket windows, explanatory guidance, undated. [Official refund guidance](https://mobile.12306.cn/otsmobile/h5/otsbussiness/info/refundAtWindow.html).

**Annotation:** This official guidance explains refund eligibility, handling and time related fees. It establishes refunding as a business process with financial consequences rather than a simple delete action. The prototype uses a disclosed flat fee and cutoff so the complete workflow can be implemented and tested within the solo scope.

**R4 Domain article.** State Taxation Administration, Ministry of Finance and China State Railway Group, Announcement on promoting fully digital invoices for railway passenger transport, Announcement 2024 No 8, dated 29 September 2024, published on the 12306 website in October 2024. [Official announcement and explanation](https://mobile.12306.cn/mormhweb/zxdt/202410/t20241023_43048.html).

**Annotation:** The announcement and accompanying explanation describe electronic invoicing after travel or payment of refund and change fees. They show that railway ticketing extends into regulated financial records. This project explicitly excludes tax invoices and uses a simulated order receipt, keeping its educational scope distinct from an operational railway platform.

The mockup values, business rules and acceptance thresholds are project specifications. The use case and activity diagrams describe this prototype rather than the internal architecture of China Railway 12306.

<!-- pagebreak -->

## 9 Team member contributions

This is a single member team. 李司翰, student ID 2453202, is responsible for the submission and owns all project roles. The table assigns responsibility; it does not assert that future implementation or user evaluation has already occurred.

| Member | Current responsibility | Planned implementation contribution |
| --- | --- | --- |
| 李司翰 2453202 | Supply project identity and teaching assistant feedback; review the scope, requirements, domain sources, models, mockups and final submission. | Design and implement the application, maintain Git history, conduct interviews and task testing, execute acceptance checks and present the result. |

AI assisted drafting, modelling and document preparation are recorded below and in the accompanying artifact log. Final authorship and submission remain with the student. There are no other team members or claimed peer reviews.

## 10 AI tools reflection

### Tool chain and costs

This SRS was prepared using the current Codex conversation. Codex inspected the supplied brief and final idea document, organised requirements, generated models and mockups, and prepared the editable report. Web lookup checked official domain articles. Bundled Python tools extracted PDF and Word content and built the document and figures; Git recorded the baseline and deliverables. These are tools used through this conversation, not additional AI assistants used by the student.

The earlier idea artifact record reports one complete five hour ChatGPT Plus usage window and 2.5 human working hours for that earlier preparation. Those figures are not reused as SRS effort. SRS specific subscription allocation, token usage and human working hours have not been supplied, so no new actual values are claimed. The student has not reported separate API expenditure for this SRS.

### Strengths and limitations

Codex helped turn broad feedback into a bounded release, stable identifiers and testable failure scenarios. Its generated requirements still needed consistency review: a browser countdown cannot authorise payment, retry handling must return the original result, and a failed refund must not release a seat. Public documentation supports domain reasoning but cannot reveal a railway's internal transaction design. AI output also cannot substitute for interviews or measured performance.

### Verification and enhancement

Preparation checks compare this document with the eleven required sections, count the introduction and reference annotations, inspect all six mockups, and cross check use cases, transitions and requirement links. Layout is reviewed through rendered pages. These checks validate the specification package, not a working system. Functional, load and participant tests remain future activities under Sections 4 and 6.

The revision applies the supplied feedback by deferring waitlisting, separating committed functions from optional polish, defining a 40 hour proposed MVP budget and protecting time for verification. The author supplied the actual one person identity and feedback. Planned user research remains labelled as planned. The accompanying `ai-artifacts-srs.md` records the actual prompt, skills, scripts and validation evidence without inventing interviews, costs or test results.

### Artifacts

The submission includes this specification, editable Markdown, diagram and mockup assets, and the AI log. The draw.io file contains four business models. Six editable Scheme C SVG screens are in `ui-prototypes`; build and preview scripts are in `work/srs`.
