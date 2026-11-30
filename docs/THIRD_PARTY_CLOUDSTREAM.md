# CloudStream dependency notice

This application now depends on the upstream CloudStream library, version 4.8.0:

- Source: https://github.com/recloudstream/cloudstream/tree/v4.8.0
- License: GNU GPL version 3, https://github.com/recloudstream/cloudstream/blob/v4.8.0/LICENSE
- Artifact: `com.github.recloudstream.cloudstream:library:4.8.0` (JitPack).

The small Android `Plugin` and `CommonActivity` host ABI implementations are in
`app/src/main/java/com/lagradost/cloudstream3/`. They integrate with the upstream
library rather than importing the CloudStream application UI. Upstream and
transitive dependencies retain their respective licenses. Distribution of the
combined application must honor the applicable GPL/source obligations.

CNC .cs3 plugins are obtained at runtime from the user-requested CNC repository.
No executable plugin bundle is redistributed in this checkout. Public registry
snapshots in unit-test resources are test-only; their retrieval and transforms
are documented beside them. No proprietary CNCVerse-Bridge application/server
implementation or patched binary is copied into this project.
