# EDUVISTA AI MAX 2.1 — Sandbox Audit Report

## Changes made in this revision

1. PDF import now returns an explicit duplicate result. A duplicate keeps the existing library entry and does not queue a redundant extraction job.
2. If PDF copying/import fails, the partial private-storage copy is deleted.
3. Book deletion and removal of book-scoped learning progress/exam records now run inside one Room transaction. Chapter/page/note/question child data continues to use Room foreign-key cascades where defined.
4. PDF retry validates the file header, PDF parser open, encryption state and page count before deleting the previous extracted page/chapter index.
5. Android app metadata is version `2.1.0` / version code `3`.

## Checks performed in the sandbox

- ZIP integrity: passed (`unzip -t`).
- Android manifest XML parse: passed.
- Drawable XML parse: passed.
- Kotlin StudyEngine compilation with a minimal `ChapterEntity` test stub: passed.
- StudyEngine runtime checks: passed for page references, four-option MCQ answer-key consistency, 100-mark exam structure (10 MCQ + 5 SQ + 3 CQ), stage unlocking order and Bengali page markers.
- Import result call-site and transactional deletion call-site consistency: checked.

## Checks not possible in this sandbox

- Full Android Gradle build, Room KSP code generation and JUnit task were not run because this environment has no installed Gradle distribution or Android SDK.
- No Android emulator or physical-device test was available. UI navigation, picker behavior, WorkManager lifecycle, TTS, storage pressure and process-death recovery are not device-verified.

## Remaining production gaps

- OCR (including Bengali OCR) is not integrated; scanned/image-only PDFs cannot yet be converted into searchable textbook text.
- VIDEO is animated text/scene presentation with Android TTS, not generated MP4 video.
- SQ/CQ answers are saved but not automatically graded. The exam result currently reports the objective MCQ score separately; it must not be represented as a fully graded 100/100 score.
- Exam countdown/resume state is not fully persisted across process death; a resumed exam needs stronger persisted timing and submission safeguards.
- MCQ practice answer-by-question persistence and a complete exam-history screen need further implementation.
- Chapter recognition and question generation are heuristic and require validation against varied textbook layouts and teacher review.
- A formal Room schema export/migration test strategy and signed release build/device QA are still required before production release.

**Conclusion:** This is an audited improvement revision, not a claim of bug-free or production-certified software. A green Android CI build and real-device QA are still mandatory.
