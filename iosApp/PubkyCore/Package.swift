// swift-tools-version:5.9
import PackageDescription

// The iOS library from a pubky-core-ffi-fork release. `iosApp/Pubky/pubkycore.swift` is its binding
// and must come from the same release: Architecture.md §7.4.
let package = Package(
    name: "PubkyCore",
    platforms: [.iOS(.v17)],
    products: [
        .library(name: "PubkyCore", targets: ["PubkyCore"]),
    ],
    targets: [
        .binaryTarget(
            name: "PubkyCore",
            url: "https://github.com/jvsena42/pubky-core-ffi-fork/releases/download/fork-v0.20.2/ios.zip",
            checksum: "9ddf5f03192415d18c725d6284f9bd78e839d1dac3db3b2d8d580498b1b1422e"
        ),
    ]
)
