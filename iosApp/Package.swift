// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "EyeField",
    platforms: [
        .iOS(.v15)
    ],
    products: [
        .library(
            name: "EyeField",
            targets: ["EyeField"]
        )
    ],
    dependencies: [
        .package(
            url: "https://github.com/AgoraIO/AgoraRtcEngine_iOS.git",
            from: "4.3.0"
        )
    ],
    targets: [
        .binaryTarget(
            name: "SharedUI",
            path: "../sharedUI/build/XCFrameworks/release/SharedUI.xcframework"
        ),
        .target(
            name: "EyeField",
            dependencies: [
                "SharedUI",
                .product(name: "RtcBasic", package: "AgoraRtcEngine_iOS")
            ],
            path: "iosApp",
            exclude: [
                "Info.plist",
                "Assets.xcassets",
                "Preview Content"
            ],
            linkerSettings: [
                .linkedFramework("UIKit"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("AVKit"),
                .linkedFramework("CoreImage"),
                .linkedFramework("CoreGraphics"),
                .linkedFramework("CoreLocation"),
                .linkedFramework("CoreMedia"),
                .linkedFramework("PhotosUI"),
                .linkedFramework("Speech"),
                .linkedFramework("Security"),
                .linkedFramework("Network"),
                .linkedFramework("UniformTypeIdentifiers")
            ]
        )
    ]
)
