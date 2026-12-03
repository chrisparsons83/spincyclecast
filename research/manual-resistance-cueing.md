# Cueing workout targets on a manual-resistance bike, HR-guided endurance rides, and body mass in watt-based calories

Research for [#19](https://github.com/chrisparsons83/spincyclecast/issues/19), part of the map [#1](https://github.com/chrisparsons83/spincyclecast/issues/1). Feeds [#13](https://github.com/chrisparsons83/spincyclecast/issues/13).

**Rider and bike context:**

- One rider on a BowFlex IC Bike SE. Resistance is a manual magnetic knob, 1–100. The app cannot change it.
- The bike reports watts, cadence and resistance over FTMS at about 2 Hz. Its watts come from a table lookup on (resistance, cadence), so watts are modelled from the knob and the pedals, not measured with a strain gauge.
- HR comes from the HR Strap.
- Rides are 45–60 min, 4×/week, for weight loss and fitness. The rider prefers endurance and especially wants steady 120–130 bpm rides.

**Builds on** [research/adaptive-training.md](https://github.com/chrisparsons83/spincyclecast/blob/research/adaptive-training/research/adaptive-training.md) (#7), which covers kcal = kJ / (GE × 4.184), CP/FTP estimation, progression levels and detraining. This file doesn't repeat those. Part (c) here only adds the body-mass question.

**Source policy:** peer-reviewed papers and vendors' own support or blog pages. Forum or secondary material is flagged where used.

---

## TL;DR (V1 recommendations)

| Question | V1 recommendation |
|---|---|
| (a) How to cue intensity | **Power is the target. Resistance + cadence is the "how to get there" hint. RPE is a sanity check.** Show a watt band (e.g. 110–125 W) with a suggested knob value at a suggested cadence ("≈ R38 @ 85 rpm"), worked out by inverting the bike's own (resistance, cadence) → watts table. Cadence bands: **endurance 80–95 rpm, threshold/hills 60–75 rpm (floor 55), VO2 intervals 90–105 rpm, sprints ≤ 30 s at 100–120 rpm.** Give cues in this order: cadence first, then resistance (Peloton's guidance). |
| (b) HR-guided endurance | Add an **HR-target ride mode**. The target is a band (e.g. 120–130 bpm), smoothed with a 5–10 s mean. Use event-driven cues with a **deadband and a lockout**: don't cue in the first ~3 min of warm-up, and after any cue wait **≥ 90–120 s** before the next one, because HR's time constant is about 65 s (range 26–133 s). Cue in knob steps sized from a ~0.4 bpm/W gain (≈ 10–15 W per 5 bpm). Expect power to **fall over the ride** at a fixed HR (cardiac drift). That is normal, so don't cue "push harder" to fight it. **Power at a fixed HR is a valid fitness trend** if it's measured the same way each time. Use the mean watts over a fixed early window (e.g. min 10–25) of HR-band rides, plotted as a rolling trend. Report decoupling (EF first half vs second half) as a secondary number. |
| (c) Body mass and kcal from kJ | **Mass does not enter a kcal estimate made from mechanical kJ.** The work-dependent cost of cycling is mass-independent. Mass enters only through (1) resting metabolism (≈ 1 kcal/kg/h), (2) the cost of moving the legs (unloaded pedalling, ≈ another 1 kcal/kg/h at moderate cadence, rising steeply with cadence), and (3) HR-based equations (Keytel). For V1, keep #7's headline **kcal = kJ × 1.0**. It is mass-free and roughly equals *net* (above-rest) exercise kcal at this rider's power, which is the number that matters for an energy deficit. Store body mass only for an optional HR cross-check or an optional ACSM-style "gross" figure. |

---

## (a) Cueing intensity on a manual-resistance bike

### The options and what each one is good for

| Cue | Strength | Weakness on this bike |
|---|---|---|
| **Watt target** | One number that captures both resistance and cadence. It is personal (scaled from FTP/CP), and it is what progression in #7 already uses | The rider can't feel watts. They need a hint of which knob value to use |
| **Resistance + cadence** | Directly actionable: "turn to 38, spin 85" | It is bike-specific. Without a power reading it isn't personal. Here the knob and cadence *define* watts through the table, so it's equivalent to a watt target once inverted |
| **RPE (Borg 6–20 or 0–10)** | Needs no sensors. Includes fatigue, heat and sleep. Validated for whole-session load (session-RPE, Foster et al. 2001, J Strength Cond Res 15(1):109–115, [doi:10.1519/00124278-200102000-00019](https://doi.org/10.1519/00124278-200102000-00019)) | Too coarse for second-by-second targets |
| **HR** | Personal, and it tracks internal strain | Lags by about a minute, drifts upward over a ride, and is affected by heat, hydration and caffeine (see b). Useless for intervals shorter than ~2–3 min |

ACSM's position stand gives equivalent intensity anchors across these scales. Moderate is **64–76% HRmax, RPE 12–13**; vigorous is 77–95% HRmax, RPE 14–17. That allows one scale to be cross-checked against another (Garber et al. 2011, Med Sci Sports Exerc 43(7):1334–1359, [doi:10.1249/MSS.0b013e318213fefb](https://doi.org/10.1249/MSS.0b013e318213fefb), Table 4). I didn't re-fetch the exact table in this session, so check the cut-points against the paper before relying on them.

### What the apps do (first-party sources)

- **Peloton.** There are two systems, both on a bike whose output is computed from cadence × resistance.
  - **Target Metrics** in regular classes are *cadence and resistance ranges* that the instructor cues. They show above the rider's live numbers and turn yellow when the rider is inside them. After class, the time in range is shown separately for cadence and resistance. Source: [Peloton blog: newest features](https://blog.onepeloton.com/our-newest-peloton-features-will-make-your-workouts-even-better), via search snippet.
  - **Power Zone** classes cue an *output zone* computed from FTP (e.g. Zone 2 endurance = 56–75% FTP). Riders choose their own cadence and resistance to get there: "whatever cadence and resistance we use to get there is our choice". Source: [Peloton: A closer look at Power Zone classes](https://www.onepeloton.com/en-GB/blog/closer-look-power-zone-classes).
  - Peloton's guidance on the order of cues: "aim to hit the cadence recommendation first, then build to reach the suggested resistance at that cadence", and "lower your resistance until you can hold the suggested cadence". Source: [Peloton: Cadence or resistance](https://www.onepeloton.com/blog/cadence-or-resistance-which-is-more-important).
  - Peloton's cadence article: 75–80 rpm at moderate resistance for 20–60 min endurance; 50–60 rpm under high resistance for muscular endurance; 100–120 rpm for short max-power efforts. Source: [Peloton: Cycling cadence](https://www.onepeloton.com/blog/cycling-cadence).
- **Zwift (non-ERG).** The workout still shows *power targets*. Without ERG, the rider "will feel the normal resistance curve" and must adjust cadence or gears to hit them. In-app "Harder"/"Easier" commands change resistance only when ERG is off. Sources: [Zwift Support: Workout Mode for Cycling](https://support.zwift.com/en_us/workout-mode-for-cycling-HkhS0S0F) and search snippets of the same page.
- **TrainerRoad.** Resistance mode "mimics the functionality of a magnetic trainer with a linear power curve; you'll need to change gears as you typically would while riding outdoors." The workout still prescribes *watts*. The only cadence advice is 80–100 rpm, and it is given for ERG mode. Source: [TrainerRoad: Smart Trainer Modes Explained](https://support.trainerroad.com/hc/en-us/articles/360024069532-Smart-Trainer-Modes-Explained).
- **JRNY (BowFlex's own app).** The official FAQ says workouts do *not* change resistance. "If you are surpassing or not quite reaching your calorie-burn targets, our coach encourages you to slow down or speed up." Difficulty is recalibrated across workouts. Source: [BowFlex JRNY FAQ](https://global.bowflex.com/nl/max-trainer/jrny-faq.html), via search snippet; the page returned 404 when fetched directly. In short, JRNY cues a *rate* target (calorie burn) and leaves the knob to the rider.

**Pattern:** every power-capable app keeps **watts as the target**, even when it can't control resistance (Zwift non-ERG, TrainerRoad Resistance mode, Peloton Power Zone). Cadence and resistance ranges are given as guidance on how to get there, and Peloton's non-PZ classes use them as the target itself.

### Cadence ranges per workout type (literature)

- **Lucía, Hoyos & Chicharro 2001**, *Preferred pedalling cadence in professional cycling*, Med Sci Sports Exerc 33(8):1361–1366, [doi:10.1097/00005768-200108000-00018](https://doi.org/10.1097/00005768-200108000-00018). Cadence was about **71 rpm on long climbs**, about **89 rpm on flat stages** and about **92 rpm in time trials**.
- **Foss & Hallén 2004**, *The most economical cadence increases with increasing workload*, Eur J Appl Physiol 92:443–451, [PubMed 15232702](https://pubmed.ncbi.nlm.nih.gov/15232702/). The most economical cadence rose from **60 rpm at 0 W to 80 rpm at 350 W**. Riders freely choose cadences above the economical one.
- **Francescato, Girardis & di Prampero 1995**, *Oxygen cost of internal work during cycling*, Eur J Appl Physiol 72:51–57, [doi:10.1007/BF00964114](https://doi.org/10.1007/BF00964114). The metabolic cost of just moving the legs rises steeply with cadence: about 0.3 W/kg at 60 rpm, 3.3 at 80 rpm and 10.3 at 100 rpm, as metabolic-equivalent intercepts from the abstract. **The flywheel watts don't count this cost.** At high cadence and low resistance the rider works harder than the watts show. This matters for (c).

### Recommended V1 cadence bands

These bands are a design choice synthesised from the sources above, not a single published table.

| Workout type | Cadence band | Notes |
|---|---|---|
| Endurance / HR-band | **80–95 rpm**, rider's choice inside it | Matches pro flat-road cadence (≈ 89), TrainerRoad's 80–100 and Peloton's 75–80+ |
| Threshold / sweet-spot / hills | **60–75 rpm**, floor 55 | Matches pro climbing cadence (≈ 71) and Peloton's 50–60 muscular-endurance work. Reach watts with resistance, not spin |
| VO2 intervals (2–5 min) | **90–105 rpm** | Higher cadence at high power is more economical (Foss & Hallén) |
| Sprints (≤ 30 s) | **100–120 rpm** | Peloton: high resistance plus high cadence is not sustainable beyond 20–30 s |
| Recovery | 80–90 rpm, very light resistance | |

### How to cue on this bike

- The bike's watts are `table(resistance, cadence)`, so the app can **invert the table**. For a watt target and the workout's cadence band, compute the knob value that gives the target at mid-band cadence. Display it as: `TARGET 110–125 W · ≈ R38 @ 85 rpm`.
- Learn the table from the rider's own Samples, as a (resistance, cadence) → watts lookup with interpolation. Don't hard-code it. This needs no BowFlex documentation.
- Cue in the order *cadence → resistance*, as Peloton does. If watts are below band, first check cadence is in band ("spin up to 85"). If cadence is fine, ask for knob steps ("+3 resistance").
- Show **time in band** per ride, as Peloton does for cadence and resistance. That number is also the "target held" signal #7's progression uses.
- **Hysteresis for nagging:** cue only after the rider has been out of band for ~10–15 s. The rider's change shows in the 2 Hz watts almost immediately, so power cues can be fast. HR cues can't be (see b).
- Use RPE only as a post-ride tap, as in #7's progression. Use it in-ride only as a fallback when the bike isn't connected.

---

## (b) HR-guided steady endurance rides

### Physiology that shapes the cue rules

- **Lag.** Hunt & Hurni 2019, *Robust control of heart rate for cycle ergometer exercise*, Med Biol Eng Comput 57:2471–2482, [doi:10.1007/s11517-019-02034-6](https://doi.org/10.1007/s11517-019-02034-6), [PMC6828638](https://pmc.ncbi.nlm.nih.gov/articles/PMC6828638/). This study identified HR as a first-order system responding to work rate:
  - nominal time constant **τ ≈ 66 s** (range across 73 models **26–133 s**)
  - nominal gain **0.39 bpm/W** (range 0.18–0.80)

  After a change in power, HR reaches about 63% of its new level in 1 τ and about 95% in 3 τ, so roughly **1–3 min**, and up to ~6 min for a slow responder. Cueing faster than this overshoots.
- **Achievable precision.** In Hunt & Hurni, a motorised controller holding a constant HR target reached RMS error of **≈ 2.5 bpm**:
  - HR sampled at 1 Hz, averaged over 5 s, with the work rate updated every 5 s
  - this held with fixed cadence and with free cadence

  Kawada et al. 1999 (Heart Vessels) reported steady-state SDs of 2.5–3.8 bpm at 60–75% of age-predicted HRmax. This is cited via Hunt & Hurni; I didn't read the original. **A 10-bpm band (120–130) is therefore easy to hold**, even allowing for the human in the loop.
- **Human-in-the-loop evidence.** Argha, Su & Celler 2017, *Heart rate regulation during cycle-ergometer exercise via event-driven biofeedback*, Med Biol Eng Comput ([UTS repository](https://opus.lib.uts.edu.au/handle/10453/44643)). This is the closest analogue to a manual bike: a PID controller that **told the rider to change cadence with auditory cues** instead of changing the load itself. Synchronising cues to the pedalling (event-driven) beat fixed-rate cues: tracking error 3.9 vs 5.0 bpm and 3.7 vs 4.4 bpm, n = 24. Cue rules taken from the abstract via search snippet; the full text wasn't readable.
- **Cardiac drift.** Coyle & González-Alonso 2001, *Cardiovascular drift during prolonged exercise: new perspectives*, Exerc Sport Sci Rev 29(2):88–92, [doi:10.1097/00003677-200104000-00009](https://doi.org/10.1097/00003677-200104000-00009). Stroke volume falls progressively from about **10–20 min** into constant-power exercise, and HR rises to compensate.
  - Montain & Coyle 1992, J Appl Physiol 73(4):1340–1350, [doi:10.1152/jappl.1992.73.4.1340](https://doi.org/10.1152/jappl.1992.73.4.1340): the rise in HR scales linearly with the dehydration accumulated (1.1–4.2% body-mass loss over 2 h in heat).
  - Consequence: **holding HR constant for 60 min means power must fall over the ride.** A cue engine that keeps demanding the opening watts will push the rider above the band.
- **Day-to-day noise.** Submaximal HR at a fixed workload varies between days, and the variation shrinks as intensity rises (Lamberts & Lambert, *Day-to-day variation in heart rate at different levels of submaximal exertion*, cited via later work; numbers not retrieved). Heat, sleep, caffeine and detraining raise it too: #7 notes +5–10% exercise HR after short detraining.

### What apps do

- **Mainstream training apps don't steer the trainer from HR.** TrainerRoad and Zwift target power, and Zwift users' requests for HR-controlled workouts remain community threads ([Zwift forum](https://forums.zwift.com/t/heartrate-controlled-workout/1269); not first-party).
- **Garmin Edge** treats HR as a range alert: set min/max or pick a zone, and "a message appears each time you cross" the boundary. Source: [Garmin Edge manual: Setting Range Alerts](https://www8.garmin.com/manuals/webhelp/edge1030/EN-US/GUID-15AC749A-87FA-43B3-B443-22629A981BB3.html). That is a pure band-crossing alert, with no lag handling.
- **Gym-console "target HR" programs** (e.g. Vision Fitness manuals) adjust resistance to keep HR within ~5 bpm of target. This is the motorised version of what the Ride Hub must cue by voice or screen.
- **TrainingPeaks** analyses HR-steady rides after the fact rather than steering them:
  - **Efficiency Factor (EF)** = normalized power ÷ average HR.
  - **Aerobic decoupling (Pw:Hr)** = the % drop in EF from the first half to the second half. It needs ≥ 20 min of steady effort, and **< 5%** is the usual "aerobically fit at this intensity" rule.
  - Source: [TrainingPeaks Help: Aerobic Decoupling and Efficiency Factor](https://help.trainingpeaks.com/hc/en-us/articles/204071724-Aerobic-Decoupling-and-Efficiency-Factor), [TrainingPeaks: EF and decoupling (Friel)](https://www.trainingpeaks.com/blog/efficiency-factor-and-decoupling/).

### Is power at a fixed HR a valid fitness trend?

**Yes, with controls.**

- **Lamberts et al. 2011**, *A novel submaximal cycle test to monitor fatigue and predict cycling performance* (LSCT), Br J Sports Med 45:797–804, [doi:10.1136/bjsm.2009.061325](https://doi.org/10.1136/bjsm.2009.061325). Riders hold fixed %HRmax stages and power is recorded.
  - Power at the fixed-HR stages was reliable and correlated with peak power and 40 km TT (**r ≈ 0.80–0.94**).
  - HR recovery correlated less well (r ≈ 0.55–0.68).
  - Follow-ups used LSCT power shifts to detect overreaching ([abstract summary](https://read.qxmd.com/read/19622525/a-novel-submaximal-cycle-test-to-monitor-fatigue-and-predict-cycling-performance)).
  - Samples were trained cyclists.
- EF is the same idea applied to normal rides, and TrainingPeaks presents it as a trend metric "for comparing similar steady workouts". Friel stresses that the workouts must be similar.
- Caveats:
  1. Drift means **the window matters**. Watts at 125 bpm in minute 15 aren't comparable with minute 50.
  2. Heat and hydration move HR. Indoors, fan and room temperature dominate.
  3. Day-to-day HR noise means only the **trend over several rides** is meaningful, not ride-to-ride changes.
  4. The BowFlex watts are a table, so the *absolute* value may be off. But the table doesn't change between rides, so the *trend* is internally consistent as long as the bike and its magnet calibration don't change.

### V1 HR-band ride rules

These are a design synthesis of the sources above.

1. **Warm-up:** 5 min ramping into the endurance power band (about 56–75% FTP, Peloton Z2). No HR cues for the first ~3 min after reaching it, because HR is still rising (about 3 τ).
2. **Smoothing:** use the 5–10 s mean HR, as Hunt & Hurni used a 5 s mean at 1 Hz.
3. **Band and deadband:** target 120–130 bpm, cueing only outside **121–129**, and only after being outside for ≥ 15–20 s.
4. **Cue size:** each cue asks for a step worth about **10–15 W**, which is about 4–6 bpm at the nominal 0.39 bpm/W. Translate it to knob steps with the inverted table at the current cadence (e.g. "−3 resistance"). Prefer resistance changes over cadence changes, so cadence stays in the 80–95 band.
5. **Lockout:** after a cue, **no further HR cue for 90–120 s** (about 1.5–2 τ) unless HR goes ≥ 5 bpm past the band edge (e.g. > 135). Then show a stronger "ease off" cue. Personalise later: τ can be fitted from the rider's own Samples.
6. **Drift handling:** expect watts to fall by a few % per half hour at a fixed HR, and say so on the Ride Screen ("HR steady, power easing: normal drift"). Never cue *up* just to restore the opening watts.
7. **Cool-down:** last 5 min with no HR cues.
8. **Metrics stored per HR-band ride:**
   - `watts_at_band` = mean watts over a fixed window (e.g. min 10–25 after warm-up), only if ≥ 80% of that window was in band
   - EF for the whole steady block
   - decoupling % (first half vs second half)
   - room temperature or a fan note, if the rider wants to log it

   Plot `watts_at_band` as a 4–6 ride rolling mean. A rising trend shows aerobic fitness improving. Decoupling < 5% at 120–130 bpm says this band is comfortably aerobic for the rider.
9. **The 120–130 bpm band should be checked against the rider's HRmax.** Without an HRmax it can't be placed in ACSM terms. For example, with HRmax ≈ 175 it is 69–74% (moderate); with HRmax ≈ 190 it is 63–68% (low-moderate). Offer to derive the band from a measured or estimated HRmax.

---

## (c) Does body mass change calories estimated from measured kJ?

### Short answer

**No, not for the work-dependent part.** For a given mechanical work, the energy the muscles must spend is that work divided by efficiency, and no body-mass term appears. #7 already gives the formula: kcal = kJ / (GE × 4.184).

- TrainerRoad says the same in first-party terms: power meters measure mechanical work, so you "work backward" with an efficiency of 19–24%, and it uses "a 1:1 Cal to kJ conversion". Body weight isn't mentioned. Source: [TrainerRoad: Calories and Power](https://support.trainerroad.com/hc/en-us/articles/115005942826-Calories-and-Power).
- A Zwift Support agent made the same point on the forum: the in-ride number is kJ of pedal work, roughly 1:1 with kcal. This was a forum reply, not a help-centre article.

### Where body mass *does* matter

The clearest primary statement is the **ACSM leg-cycling metabolic equation**, from ACSM's *Guidelines for Exercise Testing and Prescription*, metabolic-calculations chapter. Its form was checked against [a course reproduction](https://open-exam-prep.com/study-guides/acsm-ep/cardiorespiratory-prescription/metabolic-equations) because the ACSM book itself isn't online.

```
VO2 (mL·kg⁻¹·min⁻¹) = 1.8 × WR / BM  +  3.5  +  3.5
                       load term       rest   unloaded pedalling
WR in kg·m·min⁻¹ (≈ 6 × watts), BM in kg; stated valid ≈ 50–200 W, 50–60 rpm.
```

Multiplying by body mass gives absolute VO2 = **1.8·WR + 7·BM** (mL/min):

1. **Load term (1.8·WR):** proportional to watts, **independent of mass**. This term is what a kJ-based estimate covers. 10.8 mL O2/min per W × ~5 kcal/L O2 ≈ 3.24 kcal/h per W, against 3.6 kJ/h per W of work, so ≈ **0.9 kcal per kJ** (delta efficiency ≈ 27%).
2. **Resting metabolism (3.5 mL/kg/min = 1 MET ≈ 1 kcal/kg/h):** scales with mass. It would be burned anyway, so it is excluded from **net** exercise calories and included in **gross**.
3. **Unloaded pedalling (3.5 mL/kg/min ≈ 1 kcal/kg/h):** the cost of moving the legs. It scales with (leg) mass and rises steeply with cadence (Francescato et al. 1995, above; a later JSSM paper reports that study found added limb mass raised the cost, which I could not confirm from the original). The flywheel watts don't see it.
4. **HR-based estimates** (Keytel et al. 2005, already in #7) include weight explicitly, because HR alone doesn't reveal how much work was done.

The efficiency literature in #7 (Ettema & Lorås 2009: GE "strongly dependent on work rate" because of the baseline cost) is the same point seen from another angle. The baseline in items 2 and 3 is mostly mass-dependent, and it is what pulls gross efficiency below the ~24% that "kJ ≈ kcal" assumes at the low watts a recreational rider produces.

### Worked example (ACSM, 60 min at 120 W, 432 kJ of work)

| Body mass | Gross kcal (load + rest + unloaded) | Net kcal (load + unloaded) | Load-only kcal | kJ × 1.0 |
|---|---|---|---|---|
| 70 kg | ≈ 536 | ≈ 462 | ≈ 389 | 432 |
| 85 kg | ≈ 567 | ≈ 478 | ≈ 389 | 432 |
| 100 kg | ≈ 599 | ≈ 494 | ≈ 389 | 432 |

Each extra 10 kg adds about 21 kcal/h gross (about 10.5 kcal/h net). At 120 W, the kJ × 1.0 headline sits between the load-only and net figures. That means it **slightly undercounts net calories** for this rider (by about 7–13%), which is the safe direction for a weight-loss goal, as #7 argued. The implied gross efficiency of about 17–19% is consistent with Haakonssen et al. 2013's GE ≈ 19% (cited in #7).

### Caveats specific to this bike

- **The kJ here aren't directly measured.** They come from the BowFlex (resistance, cadence) table. Its absolute accuracy is unverified (see #7's gaps), and the error is likely larger than the mass effects above. Calibration error therefore dominates.
- If the BowFlex console or JRNY asks for body weight, that is presumably for its own calorie display, not for the watts table. This is unverified; no BowFlex method document was found.
- The ACSM equation is stated for 50–200 W at 50–60 rpm. At this rider's 80–95 rpm endurance cadence, the unloaded-pedalling cost is higher than 3.5 mL/kg/min (Francescato), which nudges net kcal further above kJ.

### V1 recommendation for (c)

1. Headline: **kcal = kJ × 1.0**, as in #7. It is mass-free, and it is a slightly conservative estimate of *net* exercise kcal.
2. Store **body mass** in the profile, but don't use it in the headline. It feeds only:
   - the Keytel HR cross-check from #7
   - an optional "gross incl. resting" figure ≈ net + 1 kcal/kg/h × hours, labelled as such, if the rider wants to compare with a watch
3. Don't sum the kJ-based and HR-based numbers. Don't add body mass to the kJ conversion.

---

## Gaps and caveats

- **JRNY:** only the FAQ (via search snippet) was available. No first-party detail on its cue rules was found.
- **Peloton:** the Target Metrics description came from a Peloton blog snippet, not a fetched support article. No first-party Peloton calorie method was found; third-party pages claim it uses output plus weight, but these were not trusted.
- **Zwift:** the non-ERG wording came from Zwift's support page via search snippet. The fetched page only confirmed the Harder/Easier and ERG-toggle text.
- **Argha 2017:** cue details came from the abstract. The full text (cue thresholds, deadband) wasn't readable.
- **Garber 2011:** the intensity cut-points (64–76% HRmax, RPE 12–13) are quoted from memory of the position stand's Table 4. They were not re-fetched this session.
- **ACSM equation:** checked against a course reproduction, not the ACSM book.
- **Lamberts & Lambert:** the figures on day-to-day HR variation weren't retrieved.
- **Cadence bands, cue sizes, lockout times and the `watts_at_band` window** are design choices fitted to the cited ranges, not published protocols.
- **Most cited physiology is from trained, mostly male cyclists.** For a recreational rider expect slower HR kinetics (larger τ) and possibly larger drift. That is a reason to fit τ and gain from the rider's own Samples after a few HR-band rides.
