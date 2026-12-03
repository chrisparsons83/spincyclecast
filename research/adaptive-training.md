# Estimating calories, fitness baseline, progression and detraining from power data

Research for [#7](https://github.com/chrisparsons83/spincyclecast/issues/7), part of the map [#1](https://github.com/chrisparsons83/spincyclecast/issues/1).

**Rider context (from #1):** one rider, about 60 min rides 4 times a week, never over 90 min. Goals are weight loss and fitness. The bike reports power (W) and cadence; an HR strap pairs to the phone. The baseline should be estimated from normal rides, with an optional test as a nice-to-have.

**Source policy:** peer-reviewed physiology first, then vendors' own docs or developer statements about their methods. Where only a secondary or community source exists, the text says so.

---

## TL;DR (V1 recommendations)

| Need | V1 method | Why |
|---|---|---|
| (a) Calories | `kcal = kJ_mechanical / (GE × 4.184)`. Default GE = 0.24, which gives **kcal ≈ kJ**. Show HR-based (Keytel) kcal only as a secondary cross-check | Work rate explains about 91% of the variance in energy expenditure (EE). Power is a direct measurement; HR is an indirect proxy. With a 24% default, the figure leans low, which suits a weight-loss goal |
| (b) Baseline (FTP/CP) | Keep a rolling **90-day mean-maximal power (MMP) curve**. Fit **2-parameter CP** to the best ~3, ~7 and ~12+ min efforts. Fall back to **0.95 × best 20 min**. Only raise the baseline on new evidence; lower it only through (d) | CP from field and training data is valid (SEE about 5%). This is roughly what Zwift (90-day window) and intervals.icu (single best effort of at least 3–5 min mapped to a curve) do |
| (c) Progression | **Per-workout-type level (1–10)**, a simplified copy of TrainerRoad's Progression Levels. After each ride, completion plus a 1-tap RPE moves the level +1, holds it, or moves it −1. Work in the session is scaled from FTP × level | Matches the biggest commercial adaptive system, needs no machine learning, and keeps the rider's ~240 min/week inside the ACSM weight-loss dose |
| (d) Gaps | Use a step table on days since the last ride. **<7 d: no change. 7–13 d: levels −1. 14–27 d: FTP × 0.95, levels −2. ≥28 d: FTP × 0.90, levels reset low, suggest a test.** Treat the cut as provisional: the next qualifying effort overrides it | Detraining literature: 3.6–7% VO2max loss over 2–4 weeks; performance holds for about 2 weeks in recently trained people. TrainerRoad lowers levels after time off and suggests a retest after more than 14 days off |

---

## (a) Calories from mechanical work, gross efficiency, weight and HR

### Physics

- Mechanical work (kJ) = Σ watts × seconds / 1000. With per-second samples this is just the sum of the watts divided by 1000.
- Metabolic energy = mechanical work / gross efficiency (GE). 1 kcal = 4.184 kJ. So `kcal = kJ_mech / (GE × 4.184)`.
  - GE 0.239 → kcal = 1.00 × kJ. This is the "kJ ≈ kcal" rule.
  - GE 0.20 → 1.20 × kJ. GE 0.19 → 1.26 × kJ.

### Evidence

- **Ettema & Lorås 2009, *Efficiency in cycling: a review*** (Eur J Appl Physiol, [doi:10.1007/s00421-009-1008-7](https://doi.org/10.1007/s00421-009-1008-7)):
  - EE rises linearly with work rate. "About 91% of all variance in energy expenditure can be explained by work rate, with only about 10% being explained by cadence."
  - GE is "strongly dependent on work rate", because the zero-load baseline EE matters proportionally more at low watts.
  - Implication: at the low-to-moderate watts a recreational rider produces, GE is likely below the ~24% that "kJ ≈ kcal" assumes, so the true calories are likely higher than kJ.
- **Haakonssen et al. 2013, *Energy expenditure of constant- and variable-intensity cycling: power meter estimates*** (Med Sci Sports Exerc, [doi:10.1249/MSS.0b013e31828e18e6](https://doi.org/10.1249/MSS.0b013e31828e18e6)):
  - In trained female cyclists, GE was about 19% and was unaffected by variable versus constant intensity (18.6 vs 18.4%).
  - "total mechanical work (kJ) multiplied by 5.3 (GE = 19%) provides a valid estimation of total EE during variable-intensity cycling <75% MAP." 5.3 kJ metabolic is about 1.27 kcal per mechanical kJ.
  - Group-mean GE estimates were within about 1% of calorimetry, but **individual errors were about 11%**. A per-athlete GE improves accuracy "greatly", but measuring it needs a gas-analysis lab.
  - Relevant here because intervals, hills and variance workouts do not break the method.
- **Hopker et al. 2009** (Int J Sports Med, [doi:10.1055/s-0029-1237712](https://doi.org/10.1055/s-0029-1237712)): training can raise GE. The kcal-per-kJ figure therefore drifts slightly downward as the rider gets fitter. This is a second-order effect, ignore it in V1.

### Body weight

Body weight is **not an input** to the power method, because the watts already measure the work done. Weight matters in two places only:

1. The HR-based equation below.
2. Optional "net" calories (gross minus resting metabolism). The resting part is small for a 60 min ride, and this subtraction can be skipped in V1.

### HR-based alternative (Keytel et al. 2005)

**Keytel et al. 2005, *Prediction of energy expenditure from heart rate monitoring during submaximal exercise*** (J Sports Sci 23(3):289–297, [doi:10.1080/02640410470001730089](https://doi.org/10.1080/02640410470001730089)). The coefficients below were checked against the author's UCT thesis ([open.uct.ac.za](https://open.uct.ac.za/items/05b814f9-5321-4a29-92cc-efdab56535c1), ch. 4). This is the version without VO2max:

```
EE (kJ/min), male   = -55.0969 + 0.6309·HR + 0.1988·weight_kg + 0.2017·age
EE (kJ/min), female = -20.4022 + 0.4472·HR - 0.1263·weight_kg + 0.074·age
kcal/min = EE / 4.184
```

- This model explained 73.4% of the variance (r = 0.857). Adding VO2max raised that to 83% (r = 0.913).
- It was derived from steady-state stages at 35–80% VO2max, so it is weakest for short intervals, where HR lags power.
- HR is also pushed up by heat, caffeine and detraining: Mujika & Padilla report a 5–10% higher exercise HR after short-term detraining.

### Recommendation

1. Primary figure: `kcal = kJ × 1.0`, i.e. GE 0.24.
   - This is the industry convention, and Ettema's work-rate argument suggests it undercounts slightly for a recreational rider. Undercounting is the safe direction for a weight-loss goal.
   - Store GE as a single profile constant so it can be changed later (for example to 0.21–0.22 → about 1.1 × kJ).
2. If HR is present, compute Keytel kcal too and show it as a secondary figure or keep it for trends. Never sum the two.
3. Store kJ per ride. It is the raw quantity, and kcal is derived from it at display time.

**What apps do:** none of the three vendors' docs reviewed here describe their calorie formula. "kJ ≈ kcal" is the widely used convention, but I found no first-party method doc for it.

---

## (b) Estimating FTP / critical power from normal rides

### Concepts

- **Critical power (CP)** is the asymptote of the power–duration hyperbola, `t = W′ / (P − CP)`. W′ is a finite work capacity above CP, measured in kJ. Source: Jones et al. 2010, *Critical power: implications for determination of VO2max and exercise tolerance*, Med Sci Sports Exerc, [doi:10.1249/MSS.0b013e3181d9cf7f](https://doi.org/10.1249/MSS.0b013e3181d9cf7f).
- The linear form is `Work = CP·t + W′`. CP is the slope of best-effort work against duration, so you can fit it with least squares on 2–3 points.
- **FTP** is nominally the mean power of a 60 min time trial (MacInnis 2019). In practice, CP and FTP are close enough to drive training zones.

### Evidence that "normal ride" data works

- **Karsten et al. 2015** (Eur J Appl Physiol, [doi:10.1007/s00421-014-3001-z](https://doi.org/10.1007/s00421-014-3001-z)), experiment 3:
  - CP was computed from "the highest 3, 7 and 12 min power outputs ... extracted from field training and racing data".
  - Against lab CP: SEE 5.2%, limits of agreement −34 to +44 W, ICC 0.99.
  - Valid and reliable, provided the efforts in the data were near-maximal.
- **Karsten et al. 2014** (Int J Sports Med, [doi:10.1055/s-0033-1349844](https://doi.org/10.1055/s-0033-1349844)): field all-out efforts of 3, 7 and 12 min gave CP within about ±11 W of lab CP, but W′ errors were about 27%. **Trust CP, not W′.**
- **MacInnis et al. 2019** (Int J Sports Physiol Perform, [doi:10.1123/ijspp.2018-0100](https://doi.org/10.1123/ijspp.2018-0100)):
  - 20 min time-trial power: R² = 0.92 with 60 min power.
  - 4 min: R² = 0.95. CP from 4 + 20 min: R² = 0.82.
  - Here 60 min power was about 90% of 20 min power (309 vs ~343 W). The popular 95% factor can therefore overestimate.

### What the apps do (first-party where available)

- **intervals.icu (eFTP)**, from developer statements on the [intervals.icu forum](https://forum.intervals.icu/t/what-goes-in-to-calculating-the-eftp/3812):
  - It does not fit a curve to your own data. It needs "a max effort of long enough duration" to place you on one of "many pre-defined power curves modelled from real world data" (Morton 3-parameter fits). eFTP is "the 1h point on that curve".
  - The minimum effort duration is set by "eFTP Min Duration". It defaulted to 3 min, and the developer called that "likely too short for many people" and planned 5 min.
  - eFTP decays slowly when no max efforts are seen. The rate is not documented.
- **Zwift (zFTP)**, from the [Zwift Fitness Metrics FAQ](https://support.zwift.com/en_us/fitness-metrics-faq-Sk0Cebzti):
  - "zFTP is calculated using your peak power values from the last 90 days."
  - Efforts of 12–50 min have the greatest impact. If those don't look maximal, shorter efforts are weighted more heavily.
  - The older in-ride auto-FTP is reported as 95% of best 20 min. That comes from Zwift Insider, a secondary source.
- **TrainerRoad (AI FTP Detection)**, from [TrainerRoad support](https://support.trainerroad.com/hc/en-us/articles/4415864080155-How-to-Use-AI-FTP-Detection):
  - A proprietary ML model over all rides with power, structured or not. HR is optional but recommended.
  - Needs 10 workouts or imported history. A new detection is offered every 28 days, and the rider accepts or declines it.
  - It can predict FTP decreases after breaks lasting weeks to months.

### Recommendation

1. Persist a per-ride MMP curve: best average power for 1 s … 60 min, computed from the per-second samples. Maintain a rolling 90-day best (the Zwift window).
2. Compute CP by least squares of work against time over the 90-day bests at about 3, 5, 7, 12 and 20 min. Fit only durations ≥ 3 min, since Karsten used 3–12 min.
3. Fallbacks:
   - If the fit has fewer than 2 usable points, or gives an implausible slope, use 0.95 × best 20 min.
   - With no 20 min effort either, use 0.75 × best 5 min as a very rough seed. This is an engineering heuristic, not from a primary source.
   - On first launch, ask for a rough seed or run a short ramp/20 min test (the optional test from #1).
4. **Ratchet up, decay down.** Raise the baseline automatically when a new estimate exceeds the current one by more than about 2–3% (the CV noise reported by Karsten). Never lower it from "non-maximal" rides. Lower it only through the gap rule in (d), or through an explicit test or manual edit.
5. **The weight-loss caveat.** A rider doing mostly moderate rides may never produce maximal efforts, so a passive estimate will lag true fitness. Mitigation: let generated interval and hill workouts sometimes end with an optional "best effort" block (for example a 5 min or 12 min all-out). This seeds the curve without a formal test.
6. Optionally show the result as a proposal, as TrainerRoad does ("New baseline detected: 182 W, accept?"). This keeps the single user in control.

---

## (c) Progressive overload for interval / hill / variance workouts

### Dose context

- **ACSM weight-loss position stand.** Donnelly et al. 2009, Med Sci Sports Exerc, [doi:10.1249/MSS.0b013e3181949333](https://doi.org/10.1249/MSS.0b013e3181949333):
  - 150–250 min/week of moderate activity gives "only modest weight loss".
  - ">250 min/wk" is associated with clinically significant loss and better maintenance.
  - The rider's 4 × 60 = 240 min sits right at that threshold. **Consistency and volume matter more than intensity for the weight goal.** Progression should therefore not make rides so hard that they get skipped.
- **ACSM general fitness position stand.** Garber et al. 2011, [doi:10.1249/MSS.0b013e318213fefb](https://doi.org/10.1249/MSS.0b013e318213fefb): ≥150 min/week moderate, or ≥75 min/week vigorous, or a mix. Progression should be gradual.
- **Intensity is the lever for fitness.** Hickson et al. 1985 ([doi:10.1152/jappl.1985.58.2.492](https://doi.org/10.1152/jappl.1985.58.2.492)): cutting intensity by one-third lost VO2max gains even with frequency and duration held. This argues for keeping 1–2 harder sessions a week.

### What TrainerRoad does

- Source: the [TrainerRoad Progression Levels blog](https://www.trainerroad.com/blog/progression-levels-what-they-are-and-how-to-use-them/) (first-party).
- Seven **Progression Levels**, one per power zone, "individually measured on a scale from one to ten". Workouts carry **Workout Levels** in the same units.
- After each workout:
  - Completing one rated above your current level in that zone raises the level.
  - Struggling may drop it slightly.
  - Matching your level holds it.
- When FTP rises, levels drop proportionally so workouts don't suddenly get harder. When FTP falls, levels only drop if you then struggle.
- Levels decline during extended time off.

### Recommendation (V1 engine)

1. **Three workout families** matching #1: Intervals (VO2/threshold), Hills (sustained sweet-spot/threshold climbs at low cadence, cued by resistance) and Variance (endurance with surges). Each family has a level from 1.0 to 10.0.
2. **Level → workout parameters.** A small table per family maps level to work-interval duration × count × %FTP. For example, Intervals L1 is 4 × 2 min @ 105% and L10 is 5 × 5 min @ 115%. The ride is always 60 min, with warm-up, cool-down and filler at endurance (~60–70% FTP). This keeps the generator deterministic and testable.
3. **After each ride**, one tap: Easy / Moderate / Hard / Very hard / Failed. Also detect from data whether target power in the work intervals was held (≥ 90% of target).
   - Completed + Easy/Moderate → +1.0 (or +0.5 if Hard)
   - Very hard → hold
   - Failed → −0.5 to −1.0
4. **Weekly template** for 4 rides: 2 quality rides (Intervals and Hills, alternating emphasis) and 2 Variance or endurance rides. This keeps about 240 min/week moderate-dominant for the weight goal, with intensity for fitness.
5. **FTP coupling.** When the baseline rises by X%, lower all levels proportionally, as TrainerRoad does, so the next workout isn't a jump.
6. **Optional training-load guardrail.** Compute TSS per ride and a 42-day/7-day exponentially weighted Fitness/Fatigue (the Coggan/TrainingPeaks PMC that intervals.icu also uses, with configurable time constants).
   - The formula is `TSS = (sec × NP × IF) / (FTP × 3600) × 100`, with 1 h at FTP = 100 ([TrainingPeaks](https://www.trainingpeaks.com/learn/articles/estimating-training-stress-score-tss/)).
   - Use it to hold levels if Form (Fitness − Fatigue) is very negative.
   - This is a nice-to-have for trends. V1 can skip it, because duration is fixed and level/RPE already self-regulate.
   - Note: the NP algorithm (30 s rolling average, 4th-power mean) and the 42/7 constants come from Coggan's published work and vendor convention. The pages fetched did not spell them out.

---

## (d) Scaling back after gaps

### Evidence

- **Mujika & Padilla 2000, *Detraining ... Part I: short term*** (Sports Med 30(2):79–87, [doi:10.2165/00007256-200030020-00002](https://doi.org/10.2165/00007256-200030020-00002)), which covers less than 4 weeks of insufficient stimulus:
  - Highly trained people lose 4–14% of VO2max.
  - **Recently trained individuals: 3.6–6% loss over 2–4 weeks** of stoppage, after 4–8 weeks of training. This group is the best match for this rider.
  - Plasma volume may fall within the first 2 days. Exercise HR rises 5–10%.
  - "the endurance performance of trained athletes declines rapidly, whereas it is readily maintained for at least 2 weeks in recently trained individuals."
- **Coyle et al. 1984** (J Appl Physiol, [doi:10.1152/jappl.1984.57.6.1857](https://doi.org/10.1152/jappl.1984.57.6.1857)), on endurance-trained subjects:
  - VO2max fell **7% in the first 21 days** and stabilised **16% below** trained after 56 days.
  - Oxidative enzymes fell with a half-time of about 12 days, but stayed 50% above sedentary.
- **Maintenance is cheap if intensity is kept.** Hickson & Rosenkoetter 1981 ([doi:10.1249/00005768-198101000-00011](https://doi.org/10.1249/00005768-198101000-00011)): VO2max was maintained for 15 weeks at 2 or 4 days/week when intensity was held. A week with only 1–2 rides is therefore not a "gap".
- **TrainerRoad:**
  - Progression Levels "automatically decrease" after longer time off, to ease the return ([blog](https://www.trainerroad.com/blog/progression-levels-what-they-are-and-how-to-use-them/)).
  - A calendar time-off entry adapts the plan. TrainerRoad suggests re-testing if time off exceeds 14 consecutive days ([Calendar Annotations support](https://support.trainerroad.com/hc/en-us/articles/4404676155035-Calendar-Annotations), via search snippet; the page itself was not fetched).
  - AI FTP Detection models decreases after breaks of weeks to months.
- **intervals.icu:** eFTP decays slowly with no max efforts. The rate is undocumented (developer forum statements).

### Recommendation (V1 rule, keyed on days since the last ride)

| Gap since last ride | Baseline (FTP/CP) | Progression levels | First ride back |
|---|---|---|---|
| < 7 days | unchanged | unchanged | as planned |
| 7–13 days | unchanged (performance held for about 2 weeks) | −1 in each family | Variance/endurance |
| 14–27 days | × 0.95 (inside the 3.6–7% range) | −2 | Endurance, then resume |
| ≥ 28 days | × 0.90 (towards Coyle's long-gap plateau, conservative) | reset to ~2–3 | Endurance; suggest the optional test |

- Treat the reduction as **provisional**. Store `baseline_effective = baseline × gap_factor`. Any new qualifying effort that beats it replaces it, so the ratchet from (b) undoes the cut naturally within 1–2 weeks of riding.
- Low-frequency weeks (1–2 rides) do not trigger the table, per Hickson 1981. Only total absence does.
- These step values are a design choice fitted to the literature ranges, not a published formula. No vendor documents exact decay rates.

---

## Gaps and caveats

- No first-party calorie formula was found for TrainerRoad, Zwift or intervals.icu.
- The exact rate of intervals.icu's eFTP decay and the coefficients of TrainerRoad's time-off level decay are undocumented or proprietary.
- The "95% of best 20 min" auto-FTP rule is from secondary sources. MacInnis 2019 suggests 90% may be closer.
- The BowFlex power sensor's accuracy is unverified (see the BLE research for #1). All kJ, calorie and CP figures inherit its error.
- The Coyle and Mujika data mostly come from young men and athletes. Effect sizes for a recreational weight-loss rider are extrapolated.
