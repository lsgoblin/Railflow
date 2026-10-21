# Railway Ticket Booking and Order Management

Project Idea Submission for System Analysis and Design Assignment 1

**Reference system:** China Railway 12306  
**Team name:** [Insert team name]  
**Member:** 李司翰 (Student ID: 2453202)

## Project overview

We propose a web application for railway ticket booking and order management, using the public workflows of China Railway 12306 as the domain reference. A traveller can find a service, review the journey and passenger information, reserve a seat, complete a simulated payment, and manage the resulting order. An administrator maintains the demonstration timetable and seat inventory.

The project focuses on a complete booking lifecycle and clear explanations of each order state. It will use a controlled dataset and simulated transactions, making both successful and exceptional situations repeatable for demonstration and testing. The first release will support direct journeys; waitlisting is an extension after the core booking workflow is verified.

## Problem and motivation

Railway booking involves more than displaying trains. A booking needs to connect the correct journey, passenger, available seat, payment result and subsequent cancellation or refund. The public 12306 interface provides searches by origin, destination and date, with service and seat information [2]. Its waitlist rules describe payment, fulfilment deadlines and automatic outcomes [3], while its refund guidance demonstrates how eligibility depends on time and ticket circumstances [4]. These are documented business requirements that give the project a real operational basis.

Our design question is how to help a traveller understand whether a seat is reserved or a booking is confirmed, what deadline applies, and which action is available next. We will investigate this question through five short interviews with potential users and prototype tasks before finalising the SRS. User confusion is a hypothesis to validate; the proposal does not assume that existing products lack these explanations.

## Goals and intended users

The main goal is to complete a reliable search-to-booking-to-refund workflow. We also aim to make transaction outcomes understandable and give administrators a traceable record of order changes.

**Travellers** search services, maintain test passenger profiles and manage their own orders. The initial usability study will include students and occasional rail travellers, including users booking for the first time. **Administrators** manage services, fares and inventory, and inspect order events. A **simulated payment service** is an external actor within the demonstration, returning controlled success, failure and duplicate responses.

**Core journey:** Search services > Review journey and passenger > Reserve seat > Complete simulated payment > View confirmed order > Request refund when eligible.

<!-- pagebreak -->

## Proposed solution and scope

The minimum viable product will include the following capabilities. Its booking rules will be specified explicitly in the SRS so that each result can be explained and checked.

| Capability | Proposed behaviour |
| --- | --- |
| Accounts and passengers | Register and sign in; maintain synthetic adult passenger profiles; restrict order access to the owner and authorised staff. |
| Service search | Search by origin, destination and date; compare departure time, arrival time, fare and availability. |
| Booking and seat reservation | Review the selected journey and passenger; create an unpaid order only when a seat can be reserved. |
| Simulated payment | Produce controlled success or failure; confirm the order once; expire an unpaid reservation at its deadline. |
| Order management and refund | View current state and history; cancel unpaid orders; preview and confirm an eligible simulated refund. |
| Administration | Maintain demonstration services, prices and seat inventory; inspect the event history without silently rewriting confirmed bookings. |

### First release boundaries

The first release will use approximately ten scheduled services per demonstration day, one seat class and one adult passenger per order. Each service is sold between its defined origin and destination. Timetables, fares, passenger identities and payments are test data. The initial reservation window will be ten minutes, a project setting rather than a claim about the current 12306 rule. The demonstration refund policy will use a configured pre-departure cutoff and fee, displayed before confirmation; the SRS will define those settings and their differences from the full railway policy.

Connections to live railway inventory, identity verification providers, banking services, station gates and national-scale operations are outside the first release. Intermediate-station inventory, multiple passengers, student or child fares, complex policy exceptions and ticket changes are later possibilities.

### Extension and key characteristics

The first extension is a waitlist for one selected service and passenger, with a simulated advance payment, a fulfilment deadline, user cancellation and an explicit result. A published project rule will determine allocation when seats become available. This is a simplified model inspired by the documented 12306 waitlist [3]. It will be attempted only after reservation, expiry and refund tests pass.

Every order will show its current status, applicable deadline, allowed actions and a timestamped history. The server will control state changes; payment and refund retries must not create duplicate effects. The application will be responsive, use role permissions and keep synthetic identity details masked outside editing views.

### Proposed usability and reliability targets

At least four of five prototype participants should complete a prepared booking without assistance within three minutes, and identify the current order status and next action correctly. Search should return within two seconds for the demonstration dataset under twenty concurrent test users. Acceptance tests must show no overselling when two users request the final seat, and exactly one release of a reservation on cancellation or expiry. These are proposed targets to measure, not results already achieved.

<!-- pagebreak -->

## Market context and project distinction

We surveyed the following real products through their public documentation. Their stated functions provide comparison evidence; the observations about project scope are our assessment of fit for this coursework.

| Product | Documented utility | Boundary relevant to our project |
| --- | --- | --- |
| China Railway 12306 [2, 3, 4] | Journey search, booking-related information, waitlist rules and refund guidance provide the primary domain reference. | Its full public rule set is broader than our first release. Public pages describe behaviour but do not reveal the complete internal inventory or transaction design. |
| Trip.com China Trains [5] | Offers China train booking, booking changes and cancellations, seat preferences and sold-out alternatives. | Its travel-platform scope is broader than our focused order-management application. Seat preference is described as a request, rather than a guaranteed allocation. |
| Trainline [6] | Provides access to booked tickets, booking changes, refund eligibility information and refund summaries. | Its documented flows are useful interaction references. Ticket conditions from its railway markets cannot be transferred directly to a China-focused prototype. |

Our proposed distinction is a focused booking experience where the order summary explains the deadline, state transition and next available action together. For example, after payment failure the traveller sees that the order is still awaiting payment and when the reservation expires; after expiry the traveller sees that the seat has been released and a new search is required.

This is a design direction to evaluate, not a claim of a globally new ticketing feature. Interviews and task testing will determine whether the proposed presentation improves understanding. The system also provides repeatable administrator scenarios for the last available seat, payment failure, expiry and refund, enabling the team to demonstrate the business rules reliably.

## Proposed technology

We propose one server application with a relational database, avoiding unnecessary deployment components while retaining the transactions needed for seat and order consistency.

| Layer | Proposed choice and purpose |
| --- | --- |
| Platform and languages | Responsive browser application; Python, HTML, CSS and small amounts of JavaScript. |
| Application framework | Django for models, server-rendered pages, account handling and an administration interface [7]. |
| User interface | Django templates and Bootstrap for reusable responsive forms, tables and navigation [9]. |
| Data and consistency | PostgreSQL; transaction boundaries and row locking will be considered for contested inventory updates [8]. |
| Collaboration and modelling | Git and GitHub for review and backlog tracking; diagrams.net for models; a shared document space for research and decisions. |
| External services | GitHub for collaboration. Railway data, payments and notifications will be local simulations in the first release. |

The user-facing system will not require an LLM to allocate seats or move money. AI assistance will support requirements drafting, later agentic development, code review and test design, with human review of accepted changes. Technology choices remain subject to team familiarity and instructor feedback.

<!-- pagebreak -->

## Team organisation and delivery plan

The following allocation is proposed for a team of up to four students. Roles will be combined if the actual team is smaller; all members will review the scope and final submission.

| Member | Lead responsibility | Professional growth goal |
| --- | --- | --- |
| 李司翰 | Domain research, interviews, backlog and proposal coordination. | Turn public rules and user needs into clear, traceable requirements. |
| [Member 2] | Service, passenger, seat and order data modelling. | Develop transaction and consistency reasoning. |
| [Member 3] | Interface sketches and usability evaluation. | Design and evaluate understandable booking interactions. |
| [Member 4] | Business process models, verification scenarios and integration planning. | Improve exception handling, test design and collaborative review. |

We will use a lightweight agile process: a shared backlog, short weekly planning and review meetings, and peer review of each deliverable. Research findings and instructor feedback will become backlog items; feature additions require an explicit scope decision. Later implementation will use agentic development as required by the course, with reviewed changes and recorded validation.

### Preliminary schedule

| Period or milestone | Planned output |
| --- | --- |
| 29 September to 5 October 2026 | Confirm team roles; compare public product workflows; conduct five short interviews; refine the problem and boundaries. |
| 6 to 11 October 2026 | Revise the proposal and initial journey sketch; review sources, scope and AI reflection; rehearse if volunteering to present. |
| 12 October 2026 before 13:30 | Submit the idea material to Canvas. Classroom presentation is optional and requires advance sign-up [1]. |
| 13 to 22 October 2026 | Incorporate feedback; prepare the SRS, detailed use cases, process models, non-functional requirements and UI mockups. |
| 23 October 2026 before 19:00 | Submit the SRS and modelling files to Canvas [1]. |
| After later briefs are issued | Design, implement and validate the core release; consider waitlisting after core acceptance criteria pass. |

### Anticipated challenges

| Risk | Proposed response |
| --- | --- |
| Scope grows toward the full platform | Keep direct journeys and one-passenger orders as the baseline; review extensions separately. |
| Simultaneous booking or repeated payment | Specify atomic reservation and idempotent transaction results; test final-seat contention and retries. |
| Expiry and refund disagree with inventory | Define a single order lifecycle; test deadline boundaries and repeated cancellation or refund requests. |
| Public rules change or pages conflict | Record source dates; prioritise current specialised rule pages; document prototype simplifications. |
| Uneven workload or late integration | Review backlog ownership weekly; agree shared data definitions early; use peer review and a running integration checklist. |

<!-- pagebreak -->

## AI tools reflection

### Tool chain and tasks

This preparation used Codex for assignment interpretation, scope development, source comparison and English proposal drafting. Web tools checked official product descriptions. Bundled Python with pypdf extracted the assignment and python-docx produced the editable report. Microsoft Word and Poppler provided the layout preview. The authoring script preserved the English source.

### Cost and human working hours

**Actual subscription or API cost:** [Enter the team's actual cost or apportioned subscription fee]. **Token usage and free-tier limits:** [Enter measured usage or state that usage was unavailable; record any limit reached]. **Human working hours:** [Enter actual hours by member, including source review and editing]. Billing information and student working hours were not available during this preparation and have not been estimated as actual expenditure.

### Strengths and limitations

Codex helped organise the assignment coverage and examine exceptional booking situations; its suggestions needed source checks and scope decisions. Web tools enabled comparison with primary documentation, but some search results and static pages retained older rules. PDF extraction was useful for text, while document rendering was needed separately for layout. No user interview or prototype performance result was generated by these tools.

### Verification and enhancement

The proposal was checked against the supplied assignment's idea-submission topics. Product functions were cross-checked with official 12306, Trip.com and Trainline pages. The dedicated current waitlist page was selected instead of older limits appearing in historical or static pages. Refinement narrowed the release to direct journeys and simulated transactions, made waitlisting conditional on core correctness, and changed the usability claim into a measurable research hypothesis. Team review, interviews and final cost entries remain to be completed before submission.

### Artifacts

Supporting files are `rail-ticket-idea-en.md`, `rail-ticket-idea-zh.md`, `ai-artifacts.md` and `build_idea_document.py`. The AI artifact record preserves the relevant user prompts, source links, skill usage and preparation method. Team members should add their own prompts, edits and verification evidence as work continues.

## References

Public sources were checked on 29 September 2026. Each product statement is cited in the relevant section; proposed behaviour and targets belong to this project.

[1] Course assignment. *System Analysis and Design Group Project Assignment 1*. Supplied PDF, pp. 1–3.

[2] China Railway 12306. [Ticket search interface](https://kyfw.12306.cn/otn/leftTicket/init).

[3] China Railway 12306. [Waitlist purchase rules](https://mobile.12306.cn/otsmobile/h5/otsbussiness/houbuRules/houbuRules.html).

[4] China Railway 12306. [Refund and change guidance](https://mobile.12306.cn/otsmobile/h5/otsbussiness/info/orderWarmTips.html?hiddenNav=true&tabIndex=6).

[5] Trip.com. [China train booking guide and FAQs](https://www.trip.com/trains/china/).

[6] Trainline. [How to manage your booking](https://www.thetrainline.com/information/how-to-manage-your-booking).

[7] Django Software Foundation. [Django at a glance](https://docs.djangoproject.com/en/stable/intro/overview/).

[8] PostgreSQL Global Development Group. [Explicit locking](https://www.postgresql.org/docs/current/explicit-locking.html).

[9] Bootstrap. [Getting started](https://getbootstrap.com/docs/5.3/getting-started/introduction/).
