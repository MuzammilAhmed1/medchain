# MedChain — full MVP

An AI + blockchain medicine supply-chain tracking MVP: manufacturers create
batches, hand them through distributors to pharmacies, every step is
recorded on-chain, and anyone can verify a batch by ID or QR code. Built in
four phases — see `MedChain-MVP-Plan.md` for the sitemap, design system,
and architecture this follows.

## What's in here

| Folder | What it is | Verified how |
|---|---|---|
| `medchain-frontend/` | React + Vite + Tailwind UI, wired to the real API | `npm run build`, `npm run lint`, and `node --test tests/featureHelpers.test.mjs` |
| `medchain-backend/` | Spring Boot API — auth, batches, transfers, verification, blockchain writes, AI integration, simulated IoT cold-chain, intelligent alerts, recall workflows | `mvn clean test` |
| `medchain-ai-service/` | FastAPI rule-based risk, cold-chain anomaly, expiry prediction, and demand/inventory optimization | `pytest -v` |
| `medchain-contracts/` | Solidity traceability contract (Hardhat) | `npx hardhat compile` & `npx hardhat test` |

Each folder has its own README with full detail — including two honest
verification notes worth reading before you dig in: `medchain-backend/README.md`
explains why that one couldn't be compiled where this was built, and
`medchain-contracts/COMPILE_NOTE.md` explains how the contract was verified
without Hardhat's own compiler (a sandbox networking artifact, not a
contract problem).

## Run order

Each piece is independent to build, but the demo flow needs all four
talking to each other:

```
1. medchain-contracts   npx hardhat node          # local chain, keep running
                         npx hardhat ignition deploy ignition/modules/MedicineTraceability.ts \
                           --network hardhatMainnet
                         # note the deployed contract address

2. medchain-ai-service   python3 -m venv venv && source venv/bin/activate
                         pip install -r requirements.txt
                         uvicorn app.main:app --port 8000

3. medchain-backend      # create the Postgres DB (see its README)
                         export MEDCHAIN_CONTRACT_ADDRESS=<address from step 1>
                         mvn spring-boot:run

4. medchain-frontend     npm install
                         npm run dev
```

Then open the frontend, log in as `priya@abcpharma.com` / `password123`
(full seeded account list in `medchain-backend/DemoDataSeeder.java`), and
walk the demo flow: create a batch → transfer to a distributor → log in as
that distributor → receive it → transfer to a pharmacy → verify by QR →
open the batch details page to see the blockchain history and AI risk
analysis together.

The frontend degrades gracefully if you skip steps 1–2: batches and
transfers still work, they just show "not yet analyzed" / an empty
blockchain history instead of fabricating a result.

## Implemented Enterprise Modules (100% Software-Only)

1. **Simulated IoT Cold-Chain Monitoring (`SIMULATED`)**
   - Backend scheduler (`ColdChainSimulatorService`) generates configurable, realistic temperature & humidity streams per batch without physical sensors, retaining up to 300 simulated readings per batch in PostgreSQL and broadcasting live SSE events (`COLD_CHAIN_READING`, `COLD_CHAIN_ALERT`).
   - Configurable medicine category storage ranges (`COLD_CHAIN_STANDARD`, `ULTRA_COLD_VACCINE`, `FROZEN_BIOLOGIC`, `AMBIENT_CONTROLLED`) and custom min/max temp/humidity thresholds.
   - Supports start, pause, resume, stop, reset, and condition overrides (`NORMAL`, `TEMP_BREACH`, `HUMIDITY_BREACH`, `CRITICAL`), plus duration/recurrence-aware breach detection and `ACTIVE` / `ACKNOWLEDGED` / `RESOLVED` alert lifecycle.

2. **Automated Intelligent Alert System**
   - Extends the unified `Notification` store & SSE stream across `EXPIRY`, `COLD_CHAIN`, `SUPPLY_CHAIN`, `AI_RISK`, and `RECALL` categories.
   - Scheduled + on-demand scanning (`IntelligentAlertScheduler`) detects expired or expiring batches (configurable via `MEDCHAIN_ALERT_EXPIRY_WINDOW_DAYS`), pending transfers (`MEDCHAIN_ALERT_PENDING_TRANSFER_HOURS`), delayed transit (`MEDCHAIN_ALERT_DELAYED_TRANSIT_HOURS`), missing blockchain confirmations, and overdue recalls, with cooldown deduplication and org-level authorization.
   - UI includes the slide-over `NotificationDrawer` and `/app/notifications` (`NotificationCenter`) with severity/category/status filters, search, and deep links.

3. **AI Demand Forecasting & Inventory Optimization**
   - Extends FastAPI `demand_forecaster.py`, Spring `PredictionService`, and `/app/forecasts` (`ForecastDashboard`) with configurable 7/14/30/60-day horizons, organization scoping, trend direction, days of supply, reorder & surplus quantities, and actionable optimization actions (`REORDER_MEDICINE`, `TRANSFER_SURPLUS`, `REDUCE_OVERSTOCK`, `PRIORITIZE_EXPIRING`, `INVESTIGATE_SHORTAGE`, `INVESTIGATE_DEMAND`).

4. **Smart Medicine Recall Management System**
   - Tracks structured `RecallCase` and `RecallAffectedOrg` records under `/api/v1/recalls` and `/app/recalls`, automatically tracing downstream custody organizations and transfers from PostgreSQL (`INITIATED -> NOTIFICATIONS_SENT -> ACKNOWLEDGED -> RECOVERY_IN_PROGRESS -> RECOVERED -> CLOSED`).
   - Integrates with on-chain `MedicineTraceability.recallBatch` (honestly reporting `CONFIRMED`, `FAILED`, or `DISABLED` blockchain state) and surfaces red recall warning banners on public QR verification (`/verify`).
