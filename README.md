# ♻️ EcoConnect

**An Offline-Capable Waste Segregation Guide and Collection Request Application for Android**

EcoConnect helps residents sort waste correctly and arrange pickups with designated garbage collectors, even when the internet connection is unreliable. The waste guide works fully offline, collection requests are saved on the phone until they can be sent, and a pickup can be confirmed phone-to-phone over Bluetooth when neither side has signal.

<p align="center">
  <img src="docs/screenshots/resident-dashboard.png" width="220" alt="Resident dashboard">
  &nbsp;
  <img src="docs/screenshots/collector-dashboard-new.png" width="220" alt="Collector dashboard">
  &nbsp;
  <img src="docs/screenshots/ai-scanner-recyclable.png" width="220" alt="AI waste scanner">
</p>

> CS 312: Mobile Computing · Final Project · Group 10 · CS-3103
> College of Informatics and Computing Sciences, Batangas State University – Alangilan Campus
> 1st Semester, AY 2026–2027

---

## Table of Contents

- [Why EcoConnect](#why-ecoconnect)
- [Features](#features)
- [Architecture](#architecture)
- [How Mobile Computing Is Used](#how-mobile-computing-is-used)
- [Tech Stack](#tech-stack)
- [How to Use the App](#how-to-use-the-app)
  - [Resident Dashboard](#resident-dashboard)
  - [Collector Dashboard](#collector-dashboard)
  - [Confirming a Pickup](#confirming-a-pickup)
- [Request Status Reference](#request-status-reference)
- [Getting Started (Development)](#getting-started-development)
- [Testing and Evaluation](#testing-and-evaluation)
- [Scope and Limitations](#scope-and-limitations)
- [Team](#team)

---

## Why EcoConnect

Proper segregation depends on knowing which category an item belongs to under the rules of a specific campus or community, and those rules are rarely at hand when someone is standing over a bin. After sorting, people often don't know how to reach a collector or whether one is available. Patchy internet makes it worse: requests get half-sent or re-sent as duplicates, and pickups done without a connection leave no shared record.

EcoConnect addresses each of these:

| Problem | EcoConnect's answer |
|---|---|
| Unsure which bin an item goes in | Offline guided questions plus an optional AI photo scanner |
| Local rules not easy to find | Disposal instructions based on the selected campus/community's reviewed rules |
| No clear way to reach a collector | In-app pickup requests that collectors accept, decline, or reschedule |
| Requests lost or duplicated on bad connections | Requests saved locally, auto-sent when online, each with a unique ID |
| No record of offline pickups | Two-party confirmation online, with Bluetooth as the offline fallback |

**Target users:** students, school staff, community residents, designated garbage collectors, and waste-management coordinators (who provide and review the disposal rules).

---

## Features

- **Offline Waste Guide ("Which bin?")** – Answer up to four yes/no questions to find an item's category (**Biodegradable**, **Recyclable**, **Residual**, or **Special / Hazardous**) and how to dispose of it. Includes an **"I'm not sure"** option. Works with no internet.
- **AI Waste Scanner** – Photograph an item and get its category, a confidence score, and "What to do" steps. *(Needs internet; the result is a suggestion you can check against the guide.)*
- **Pickup Requests** – Request a pickup with the address, date, time, and kilograms of each waste category. The form shows which days each category is collected. Requests are saved on the phone first and sent when there's a connection.
- **Automatic Background Sync** – Saved requests and receipts upload on their own when Wi-Fi or mobile data returns, without creating duplicates. Each request records when it was created, when it was sent, and the upload delay.
- **Request Tracking** – See every request's status and which collector accepted it.
- **Collector Responses** – Collectors can **Accept**, **Decline**, or **Propose date**.
- **Two-Party Pickup Confirmation** – A pickup is recorded as **Collected** only after *both* the resident and the collector confirm.
- **Bluetooth Offline Confirmation** – With no internet, the two phones exchange a shared reference code (e.g. `EC-523D62`) and confirmations directly; receipts upload later.

---

## Architecture

<p align="center">
  <img src="docs/images/architecture.png" alt="EcoConnect system architecture">
</p>

*Solid lines need internet; the dashed line works offline. Arrows show the direction of data flow.*

EcoConnect uses a **client–server topology with a peer-to-peer fallback**:

| Component | Role | Built or reused |
|---|---|---|
| **Resident's Android phone** | Runs EcoConnect with the offline guide and locally saved requests | Custom-built |
| **Collector's Android phone** | Runs EcoConnect with saved requests and pickup receipts | Custom-built |
| **Wi-Fi or mobile data** | Internet path between the phones and the server over HTTPS | Existing |
| **Online server (Supabase)** | Stores profiles, requests, responses, and collection receipts; enforces row-level security (RLS) policies | Existing service, custom records |
| **Supabase Edge Function + Google Gemini** | Classifies scanner photos; keeps the AI key on the server and falls back to backup models when one is busy | Existing tools, custom prompt and category mapping |
| **Bluetooth Classic link** | Direct phone-to-phone confirmation during pickup when there is no internet | Existing protocol, custom exchange |

### Inside each phone

```mermaid
flowchart TB
    subgraph App["EcoConnect (Android)"]
        UI["UI layer<br/>Kotlin + Jetpack Compose<br/>Resident / Collector dashboards"]
        Guide["Waste guide<br/>(bundled, offline)"]
        Room[("Room database<br/>requests · receipts · guide data")]
        Sync["Sync worker<br/>WorkManager"]
        BT["Bluetooth Classic<br/>confirmation exchange"]
        Cam["CameraX<br/>AI scanner capture"]
    end

    UI --> Guide
    UI --> Room
    UI --> Cam
    UI --> BT
    Room <--> Sync
    BT --> Room
    Sync <-->|"HTTPS (Wi-Fi / mobile data)"| SB[("Supabase<br/>database + RLS policies")]
    Cam -->|HTTPS| EF["Supabase Edge Function<br/>→ Google Gemini"]
    BT <-.->|"Bluetooth (offline)"| Other["Other party's phone"]
```

Every write goes to the local Room database **first**. The sync worker then pushes pending records to Supabase and pulls down responses. This is what keeps the app useful offline and stops retries from creating duplicate records.

### Data model (Supabase)

| Table | What it stores |
|---|---|
| `profiles` | Resident and collector accounts |
| `collection_requests` | Each pickup request: `id`, `user_id`, `waste_items` (JSON list of category + kg), `total_kg`, `address`, schedule, and status |
| `collection_receipts` | One confirmation receipt per party per pickup: `receipt_id`, `request_id`, `user_id`, `collector_id`, `confirmed_at` |

A pickup becomes **Collected** once `collection_receipts` holds a receipt from **both** the resident and the collector for the same `request_id`:

| After the first confirmation | After both confirmations |
|---|---|
| ![One receipt per request](docs/screenshots/supabase-receipts-after-1-confirmation.png) | ![Two receipts per request](docs/screenshots/supabase-receipts-after-2-confirmations.png) |
| Each request has one receipt (2 records in total) | Each request has two receipts, one from each phone (4 records in total) |

### Communication flow

1. The resident selects a waste item and answers the guided questions.
2. The app shows disposal guidance and allows a pickup request for accepted materials.
3. The request is **saved on the phone** before sending.
4. With internet, the app sends it to the server. Without internet, it stays **Pending Submission**.
5. The collector receives the request and responds. The resident downloads the response when connected.
6. During pickup, each person taps **Confirm pickup**. With internet, each phone uploads its own confirmation receipt.
7. The pickup becomes **Collected** only when both receipts are on the server. Until then, the first phone to confirm shows *"Waiting for the collector"* or *"Waiting for the resident"* and checks again every 10 seconds, on **Check again**, and during background sync.
8. If either phone is offline, **Confirm pickup** opens the Bluetooth screen. The phones exchange the reference code and confirmations directly; both save a receipt that uploads when internet returns. Bluetooth can also finish a pickup that one side already confirmed online.

**Failure handling:** if the connection drops, the app keeps the record and retries later without creating another request or receipt. If Bluetooth disconnects mid-exchange, the transaction is shown as incomplete and can be retried.

---

## How Mobile Computing Is Used

EcoConnect is built for how phones are actually used in the field: people move between coverage areas, lose signal, and are standing right next to each other at the moment that matters.

| Mobile computing concept | How EcoConnect uses it | Key parameters |
|---|---|---|
| **Basic data communication** | Sends pickup requests and returns updates. Saves unsent requests and retries later. Unique request IDs stop the same request from appearing twice. | Request size, successful delivery, duplicate prevention |
| **Cellular communication** | Mobile data lets residents send requests, upload scans, receive updates, and confirm pickups when away from Wi-Fi. | Signal strength, coverage, delivery time, data cost |
| **Wi-Fi** | Primary link to Supabase for requests, scans, confirmations, and downloads. Mobile data takes over outside Wi-Fi range. | Distance from router, stability, connection security |
| **Bluetooth Classic** | Secondary, offline way to confirm a pickup. The two phones exchange the reference code and confirmations directly while 1–3 m apart, even in airplane mode. | Distance, pairing, transfer time, battery use |
| **Local storage (Room)** | Keeps the waste guide, requests, and receipts on the device so the app works with no connection and survives app restarts. | Persistence across restarts |
| **Background synchronization (WorkManager)** | Uploads saved requests and receipts automatically once connectivity returns. The request screen shows *Created*, *Sent at*, and *Upload delay*. | Time to sync after reconnection |
| **Device camera (CameraX)** | Captures an item photo for the AI waste scanner. The result shows the total response time and the Gemini time separately. | Image upload size, response time |

### Why Bluetooth Classic over Wi-Fi Direct

The most critical requirement is **offline collection confirmation (R3)**. Both options were compared:

| Criterion | Bluetooth Classic ✅ | Wi-Fi Direct |
|---|---|---|
| Range | Suited to nearby phones; tested at 1–3 m | Connects nearby phones; range varies by device |
| Data rate / latency | Enough for small confirmation records | Better for large transfers, but setup also takes time |
| Power | Depends on connection and transfer time | Also varies by device |
| Cost | No internet charges | No internet charges; device support must be checked |
| Security | Pairing + reference code checked on both phones | Protected connection + reference check |
| Fit | Practical for small confirmation records | Its large-transfer strength isn't needed here |

**Decision:** Bluetooth Classic. The payload is tiny and a direct phone-to-phone exchange is all that's needed.

### Communication requirements

| ID | Requirement | Measurable target | Addressed by |
|---|---|---|---|
| R1 | Save requests with no internet | All 20 test requests remain after closing and reopening the app | Local storage |
| R2 | Auto-send saved requests when internet returns | ≥ 19 of 20 reach the server within 2 minutes (controlled conditions)\* | Wi-Fi, mobile data, background sync |
| R3 | Confirm collection nearby with no internet | ≥ 9 of 10 Bluetooth confirmations finish within 10 s of connecting | Bluetooth Classic |
| R4 | Prevent duplicate requests from repeated sends | No duplicates across 20 repeated-send tests | Unique request IDs + server checks |
| R5 | Record a pickup online only after both sides confirm | In all 10 test pickups, status stays *Accepted* until both confirm (either order), then *Collected* on both phones | Wi-Fi, mobile data, server receipts, RLS policies |
| R6 | Identify waste from a photo | ≥ 8 of 10 scans return a result within 15 s on a stable connection | Wi-Fi/mobile data, Edge Function, Gemini |

\* R2 is a test target, not a scheduling guarantee. Android may defer background work.

---

## Tech Stack

| Layer | Technology | Purpose |
|---|---|---|
| App interface & waste guide | **Kotlin**, **Jetpack Compose** | Resident and collector screens, guided questions |
| Offline storage | **Room** | Requests, receipts, and guide data available offline |
| Online service | **Supabase** (Postgres + RLS) | Profiles, requests, responses, collection receipts |
| Communication & sync | **Bluetooth Classic**, **HTTPS**, **WorkManager** | Nearby confirmation; retrying saved records after reconnection |
| AI waste scanner | **CameraX**, **Supabase Edge Function**, **Google Gemini** | Photo classification with the API key kept server-side and backup-model fallback |
| IDE | **Android Studio** | Development and builds |

---

## How to Use the App

### Getting started

1. Install EcoConnect on an Android phone and open it.
2. Sign in with your **resident** or **collector** account.
3. Grant permissions when asked:
   - **Camera** – for the AI waste scanner
   - **Nearby devices / Bluetooth** – for offline pickup confirmation
4. Connect to the internet once so your account and any accepted requests are downloaded. *Offline Bluetooth confirmation only works for a request that was already downloaded.*

---

### Resident Dashboard

<p align="center">
  <img src="docs/screenshots/resident-dashboard.png" width="260" alt="Resident dashboard">
</p>

The resident home screen greets you by name and shows three counters:

| Counter | Meaning |
|---|---|
| **Segregated** | Total kilograms of waste you've had collected |
| **Requests** | Total pickup requests you've made |
| **Pending** | Requests still waiting to be collected |

Under **"What would you like to do?"** there are five shortcuts: **Waste Guide**, **Request Pickup**, **My Requests**, **Confirm Pickup**, and **Scan Waste**. The bottom bar switches between **Home**, **Guide**, **Requests**, and **Profile**.

#### 1. Identify an item with the Waste Guide *(works offline)*

<p align="center">
  <img src="docs/screenshots/resident-waste-guide.png" width="240" alt="Which bin? guided question">
</p>

1. Tap **Waste Guide** (or **Guide** in the bottom bar) to open **Which bin?**
2. Answer up to four yes/no questions. A progress bar shows *Question 1 of up to 4*. The first question checks for special or hazardous waste, such as batteries, chemicals, lamps, electronics, and medical waste.
3. Tap **Yes** or **No**. If you can't tell, tap **I'm not sure**.
4. Read the result: the category (**Biodegradable**, **Recyclable**, **Residual**, or **Special / Hazardous**) and how to dispose of it under your campus or community's rules.

#### 2. Identify an item with Scan Waste *(needs internet)*

<table align="center">
  <tr>
    <th>Recyclable result</th>
    <th>Residual result</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/ai-scanner-recyclable.png" width="240" alt="Scanner: plastic bottle, recyclable"></td>
    <td align="center"><img src="docs/screenshots/ai-scanner-residual.png" width="240" alt="Scanner: snack wrapper, residual"></td>
  </tr>
</table>

1. Tap **Scan Waste** and frame the item inside the green corners.
2. Take the photo. The result card shows:
   - the item's name and **category**
   - a **confidence** percentage
   - a short explanation
   - how long the answer took and which Gemini model answered
   - **What to do** steps (e.g. *"Keep separate from other waste"*, *"Bag securely"*)
3. Check the result against the Waste Guide if you're unsure.

> The scanner's answer is a **suggestion**. The Waste Guide remains the reference, and it is always available offline.

#### 3. Request a pickup

<p align="center">
  <img src="docs/screenshots/resident-request-pickup.png" width="240" alt="Request Pickup form">
</p>

1. Tap **Request Pickup**.
2. Enter the **Pickup address**.
3. Under **Waste category summary**, use **−** and **+** to set the kilograms for each category. Each one shows its collection days:

   | Category | Collection days |
   |---|---|
   | Biodegradable | Mon, Wed, Fri, Sun |
   | Recyclable | Tue, Thu, Sat |
   | Residual | No published day |
   | Special / Hazardous | Not collected door-to-door; see the Waste Guide |

   The **Estimated total** updates as you go.
4. Choose the **Pickup date & time**. A hint below the date says which categories are collected that day (e.g. *"Collected on Wednesday: Biodegradable"*).
5. Tap **Submit Request**. The request is saved on your phone immediately:
   - **Online:** it's sent right away and shows **Sent**.
   - **Offline:** it shows **Pending Submission** and is sent automatically when you're back online. Don't submit it again; the app won't create a duplicate.

#### 4. Track your requests

<table align="center">
  <tr>
    <th>Waiting for the collector</th>
    <th>Collected</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/resident-waiting-for-collector.png" width="240" alt="You confirmed, waiting for collector"></td>
    <td align="center"><img src="docs/screenshots/resident-request-collected.png" width="240" alt="Request collected"></td>
  </tr>
</table>

Open **My Requests** and tap a request to see its **Request details**:
- a status chip (**Accepted**, **Collected**, …) and which collector accepted it (*"Accepted by Francis Santiago"*)
- **Pickup**: date, time, address
- **Waste**: kilograms per category and the total
- **Sync**: *Created*, *Sent at*, *Upload delay*, and the *Request ID*
- once collected: *"Collected on …"* and **Receipt uploaded**

#### 5. Confirm the pickup
When the collector arrives, tap **Confirm Pickup**. See [Confirming a Pickup](#confirming-a-pickup).

---

### Collector Dashboard

<table align="center">
  <tr>
    <th>New requests</th>
    <th>My pickups</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/collector-dashboard-new.png" width="260" alt="Collector dashboard, New tab"></td>
    <td align="center"><img src="docs/screenshots/collector-my-pickups.png" width="260" alt="Collector dashboard, My pickups tab"></td>
  </tr>
</table>

The collector home screen shows your name and the **Collector** role, a sign-out button, and two counters: **New requests** and **Today's pickups**. *Last updated* shows when the list last synced with the server.

Requests are split into three tabs:

| Tab | What's in it |
|---|---|
| **New** | Requests from residents waiting for your response, marked **Sent** |
| **My pickups** | Requests you've accepted, grouped into **Today** and **Upcoming**, marked **Accepted** |
| **History** | Completed pickups |

Each card shows the resident's name, the address, the date and time, the waste breakdown, and the total kilograms.

#### 1. Respond to a request

<p align="center">
  <img src="docs/screenshots/collector-request-respond.png" width="240" alt="Collector request with Accept, Decline, Propose date">
</p>

Tap a request in **New** to see the resident's pickup details, waste breakdown, and request ID. Then choose one:
- **Accept**: the pickup moves to **My pickups**.
- **Decline**: the resident is told the request won't be collected.
- **Propose date**: suggest a different pickup date and time.

Your response is saved on the phone and synced to the server; the resident sees it the next time they're online.

#### 2. Prepare for offline areas
Before heading to an area with poor signal, open the app while connected so **My pickups** is up to date. You'll need those requests downloaded to confirm over Bluetooth.

#### 3. Confirm the pickup

<table align="center">
  <tr>
    <th>Before confirming</th>
    <th>After both confirmed</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/collector-request-confirm.png" width="240" alt="Collector request with Confirm pickup button"></td>
    <td align="center"><img src="docs/screenshots/collector-request-collected.png" width="240" alt="Collector request collected"></td>
  </tr>
</table>

Open the request from **My pickups** and tap **Confirm pickup** at the resident's location. See below.

---

### Confirming a Pickup

A pickup is only recorded as **Collected** when **both** the resident and the collector confirm it.

```mermaid
sequenceDiagram
    autonumber
    participant R as Resident phone
    participant S as Supabase
    participant C as Collector phone

    alt Both phones online
        R->>S: Upload resident receipt
        Note over R: "You confirmed ✓ Waiting for the collector"<br/>(rechecks every 10 s / "Check again")
        C->>S: Upload collector receipt
        S-->>R: Both receipts present → Collected
        S-->>C: Both receipts present → Collected
    else Either phone offline
        R-)C: Bluetooth: reference code + resident confirmation
        C-)R: Bluetooth: collector confirmation
        Note over R,C: Both phones show "Confirmed ✓" and save a receipt
        R->>S: Upload receipt when internet returns
        C->>S: Upload receipt when internet returns
    end
```

**Online (both phones connected)**
1. Each person taps **Confirm pickup**.
2. Whoever confirms first sees **"You confirmed ✓"** with a message that the pickup is recorded once the other side confirms too.
3. The app rechecks every 10 seconds, or tap **Check again**.
4. Once both have confirmed, in either order, the request shows **Collected** and **Receipt uploaded** on both phones.

**Offline over Bluetooth (either phone has no internet)**

<table align="center">
  <tr>
    <th>Resident's phone</th>
    <th>Collector's phone</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/bluetooth-confirmed-resident.png" width="240" alt="Bluetooth confirmation on resident phone"></td>
    <td align="center"><img src="docs/screenshots/bluetooth-confirmed-collector.png" width="240" alt="Bluetooth confirmation on collector phone"></td>
  </tr>
</table>

*Both phones were in airplane mode with Bluetooth on. They show the same reference code `EC-523D62`, and the confirmation finished in 0.3 s.*

1. Tapping **Confirm pickup** opens the Bluetooth **Confirm pickup** screen.
2. Turn on Bluetooth on both phones and stay within 1–3 meters.
3. Connect the phones as prompted.
4. Check that **both phones show the same reference code**. Each screen also shows the other person's name and the scheduled pickup time.
5. When the exchange completes, both phones show **Confirmed ✓** with the reference, date, time, and how long the confirmation took.
6. The pickup is marked as collected, and each phone uploads its receipt when it has internet again. Tap **Done**.
7. If the connection drops before it finishes, the transaction shows as incomplete. Try again.

> Bluetooth can also complete a pickup that one side already confirmed online.

---

## Request Status Reference

```mermaid
stateDiagram-v2
    [*] --> PendingSubmission: Request saved offline
    [*] --> Sent: Request sent online
    PendingSubmission --> Sent: Internet returns (auto-sync)
    Sent --> Accepted: Collector accepts
    Sent --> Declined: Collector declines
    Sent --> DateProposed: Collector proposes a new date
    DateProposed --> Accepted
    Accepted --> Accepted: Only one side confirmed (waiting)
    Accepted --> Collected: Both sides confirmed (online or Bluetooth)
    Declined --> [*]
    Collected --> [*]
```

| Status / message | Meaning |
|---|---|
| **Pending Submission** | Saved on your phone; will send automatically once you're online |
| **Sent** | Reached the server; waiting for a collector to respond |
| **Accepted** | A collector accepted the pickup |
| **You confirmed ✓ / Waiting for the collector (or resident)** | You confirmed the pickup; the other side hasn't yet |
| **Collected** | Both sides confirmed; the pickup is recorded |
| **Receipt uploaded** | This phone's confirmation receipt has reached the server |
| **Incomplete** (Bluetooth) | The Bluetooth exchange was interrupted; retry |

---

## Getting Started (Development)

### Prerequisites
- Android Studio (latest stable)
- A Supabase project with the `profiles`, `collection_requests`, and `collection_receipts` tables and their RLS policies
- A Google Gemini API key (stored only as a Supabase secret, never in the app)
- Two Android phones with Bluetooth for testing pickup confirmation, plus a laptop

### Setup

```bash
# 1. Clone the repository
git clone <repository-url>
cd EcoConnect

# 2. Add your Supabase credentials to local.properties (not committed)
#    SUPABASE_URL=https://<your-project>.supabase.co
#    SUPABASE_ANON_KEY=<your-anon-key>

# 3. Deploy the AI scanner Edge Function and store the Gemini key server-side
supabase functions deploy <scanner-function-name>
supabase secrets set GEMINI_API_KEY=<your-gemini-key>
```

4. Open the project in Android Studio, let Gradle sync, and run it on a device.
5. Create at least one **resident** and one **collector** account, ideally on two separate phones, to try the full request → response → pickup flow.

> Adjust the property names, function name, and paths above to match the repository.

### Android permissions used

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Syncing with Supabase and detecting when the connection returns |
| `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (Android 12+) | Offline pickup confirmation between phones |
| `CAMERA` | AI waste scanner |

---

## Testing and Evaluation

Testing used two Android phones (**Phone 1** as the resident, **Phone 2** as the collector) and a laptop running the Supabase dashboard.

| Metric | Method | Success target |
|---|---|---|
| Waste guide correctness | Compare 20 item-and-answer examples with the reviewed community guide | All 20 match |
| Offline record retention | Create 20 requests offline, then close and reopen the app | All 20 remain saved |
| Sending after reconnection | Reconnect and record when each request reaches the server | ≥ 19 of 20 arrive within 2 minutes |
| Bluetooth confirmation | 10 exchanges between phones 1–3 m apart | ≥ 9 finish within 10 s, with matching receipt references |
| Duplicate prevention | Repeat-send the same requests across 20 retry tests | No duplicate records |
| AI scanner response | Scan 10 common items and compare with the reviewed guide | ≥ 8 of 10 match the guide category |

*Android may delay background sending, so tests record the conditions under which sync occurs.*

### Test evidence

- **Bluetooth confirmation (R3):** 10 offline confirmations were captured on both phones. Each pair shows the same reference code on the resident's and the collector's screen (see [Confirming a Pickup](#confirming-a-pickup)).
- **AI scanner (R6):** 10 common items were scanned, including plastic bottles, a tin can, cardboard packaging, sachets, and snack wrappers. Each result shows its category, confidence, and response time.
- **Two-party confirmation (R5):** the Supabase `collection_receipts` table showed one receipt per request after the first confirmation and two after both sides confirmed (see [Data model](#data-model-supabase)).
- **Sync timing (R2):** each request's details screen records *Created*, *Sent at*, and *Upload delay*.

<p align="center">
  <img src="docs/screenshots/supabase-collection-requests.png" width="720" alt="collection_requests table in Supabase">
  <br><em>Test requests in the Supabase <code>collection_requests</code> table</em>
</p>

---

## Scope and Limitations

- The prototype serves **one campus or community** with a locally reviewed waste guide.
- The **guided questions** are the main, offline way to identify waste. The **AI scanner** is an optional helper that needs internet.
- New requests, updates, scans, and online confirmations need internet to reach the other person.
- Offline Bluetooth confirmation requires the accepted request to have been downloaded beforehand.
- **Not included:** payments, route planning, hazardous-waste collection, and SMS requests.

### Known risks and mitigations

| Risk | Mitigation |
|---|---|
| Incorrect disposal guidance | Rules reviewed by the campus/community before being added; "I'm not sure" option |
| Bluetooth connection problems | Early two-phone testing, clear connection instructions, retry option |
| Delayed or failed uploads | Local storage, visible upload status, manual retry |
| Duplicate requests | Unique request IDs checked before saving on the server |
| No participating collector | Designated campus contact or a clearly labeled demo collector account |
| AI scanner errors or delays | Backup models within a time limit; result shown as a suggestion linked to the guide |
| One side doesn't confirm | Pickup stays *Accepted* with a waiting message and **Check again**; Bluetooth can finish it offline |

---

## Team

**Group 10 · CS-3103**

| Member | Role |
|---|---|
| Santiago, Francis D. | Project Leader |
| De Castro, Aicert Reimiel E. | Backend Developer |
| Palicpic, Nicko S. | Frontend Developer |

Batangas State University – The National Engineering University, Alangilan Campus
College of Informatics and Computing Sciences · CS 312: Mobile Computing
