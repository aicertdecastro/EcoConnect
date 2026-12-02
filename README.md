# ♻️ EcoConnect

**An offline-capable waste segregation guide and pickup request app for Android.**

EcoConnect helps residents sort their waste correctly and request pickups from garbage collectors, even when the internet is unreliable. The waste guide works fully offline, requests are saved on the phone until they can be sent, and a pickup can be confirmed phone-to-phone over Bluetooth when there's no signal.

<p align="center">
  <img src="docs/screenshots/resident-dashboard.png" width="220" alt="Resident dashboard">
  &nbsp;
  <img src="docs/screenshots/collector-dashboard-new.png" width="220" alt="Collector dashboard">
  &nbsp;
  <img src="docs/screenshots/ai-scanner-recyclable.png" width="220" alt="AI waste scanner">
</p>

## Features

- **Waste Guide (offline)** – Answer a few yes/no questions to find out if an item is Biodegradable, Recyclable, Residual, or Special / Hazardous.
- **AI Waste Scanner** – Take a photo of an item and get its category and disposal tips, powered by Google Gemini.
- **Pickup Requests** – Residents request a pickup; collectors can accept, decline, or propose a new date.
- **Works offline** – Requests are saved on the phone and sent automatically when the internet returns.
- **Two-party confirmation** – A pickup counts as collected only when both the resident and the collector confirm it, online or over Bluetooth.

## How It Works

<p align="center">
  <img src="docs/images/architecture.png" width="640" alt="EcoConnect architecture">
</p>

Both phones sync with a **Supabase** backend over Wi-Fi or mobile data. Each phone also keeps its own local copy of the guide and requests, so the app still works offline. During a pickup with no internet, the two phones confirm directly over **Bluetooth** and upload their receipts later.

## Tech Stack

Kotlin · Jetpack Compose · Room · WorkManager · Bluetooth Classic · CameraX · Supabase · Google Gemini

## Team

**Group 10 · CS-3103** · CS 312: Mobile Computing, Batangas State University – Alangilan Campus

- Santiago, Francis D. – Project Leader
- De Castro, Aicert Reimiel E. – Backend Developer
- Palicpic, Nicko S. – Frontend Developer
