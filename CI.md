# Build and release policy

CI uses the project's original Flutter framework version and lockfile. Open/synchronize/reopen PRs and pushes to main exercise the real code and compile an unsigned ARM64 APK on the hosted runner; the APK is not uploaded or distributed. Verification branch uses the same jobs. No production backend requests, login credentials or API keys are used in tests.

Publication on main is intentionally held until the owner has installed and tested a genuinely licensed build with the per-product pinned RSA-PSS owner key and a durable verified APK signing identity. No release is signed with a debug, test or newly rotated identity. No secret value is committed, no unsigned or unlicensed APK is published, and no private app source is uploaded to a public release mirror. Existing package identity is preserved. Once verified release prerequisites are approved, add isolated signing and main-only publishing lanes with SHA256 and fingerprint validation. iOS remains unsupported by this CI until a properly signed Apple build is tested; no claim of iOS distribution.

QuizU source is public; no APK artifacts or releases are exposed before mandatory activation is verified. Previous debug-signing fallback is removed; original signer or explicitly approved durable identity required. Tests do not call the existing quiz backend or send OTP/login requests.
