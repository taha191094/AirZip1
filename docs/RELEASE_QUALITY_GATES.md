# ArZip Studio 4.3 — Release quality gates

This checklist is the release contract for the Android application. A green APK build alone is not a release approval.

## Automated gates

- [ ] Debug unit tests pass.
- [ ] Android Lint completes with zero errors; every remaining warning is reviewed.
- [ ] Instrumentation tests compile.
- [ ] APK assembles and the expected artifact is uploaded.
- [ ] Emulator smoke tests install and launch the app.
- [ ] Main screen actions remain available after Activity recreation.
- [ ] Shared-file intents are parsed without duplicate URIs.
- [ ] Audio-only media is transcoded to a playable M4A on the emulator.
- [ ] Archive path traversal and output-name collision tests pass.
- [ ] Image target-size mode meets its byte budget when feasible and reports when the target cannot be reached.
- [ ] Media target-size planning respects minimum codec bitrates and reports actual output size against the requested estimate.

## Device acceptance

Run on at least one current physical Android device before calling a build production-ready:

- Launch from a clean install and from an existing install.
- Select files from Downloads, local storage, and a cloud document provider.
- Create and extract ZIP and 7Z archives; verify nested folders and non-Latin filenames.
- Reject traversal paths and malformed archives without writing outside the selected destination.
- Cancel archive, image, PDF, and media operations; verify temporary files are cleaned.
- Optimize large images and PDFs while monitoring memory pressure.
- Transcode a short video and an audio-only file; play the outputs in another app.
- Rotate or recreate the Activity during idle and active operations; confirm there is no leaked worker or stale UI callback.
- Verify originals remain unchanged and output names do not overwrite existing files.

## Release blockers

A release is blocked by any crash, data loss, path traversal, corrupt output, unbounded memory growth, failed required CI job, or unreviewed security-sensitive dependency change.

## Known product limitations

- Media3 codec/container support depends on Android OS and device codecs.
- Current media workflow processes one media item per operation and exports at most one video and one audio track.
- PDF optimization rewrites document structure and metadata; it does not recompress embedded images, and rewriting invalidates existing digital signatures.
- Image re-encoding can reduce quality; PNG is lossless but is not guaranteed to become smaller.
- Some already-compressed inputs can become larger after optimization.

Update this checklist whenever a supported format, processing limit, or release dependency changes.
