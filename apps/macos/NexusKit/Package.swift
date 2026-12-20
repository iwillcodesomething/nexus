// swift-tools-version:5.9
// Nexus macOS çekirdeği. NexusProtocol içindeki .pb.swift dosyaları tools/gen-proto.sh ile üretilir.
import PackageDescription

let package = Package(
    name: "NexusKit",
    platforms: [.macOS(.v14)],
    products: [
        .library(name: "NexusCore", targets: ["NexusCore"]),
        .executable(name: "nexus-testserver", targets: ["nexus-testserver"]),
    ],
    dependencies: [
        .package(url: "https://github.com/apple/swift-protobuf.git", from: "1.28.0"),
        .package(url: "https://github.com/apple/swift-certificates.git", from: "1.6.0"),
        .package(url: "https://github.com/apple/swift-asn1.git", from: "1.3.0"),
    ],
    targets: [
        .target(
            name: "NexusProtocol",
            dependencies: [.product(name: "SwiftProtobuf", package: "swift-protobuf")],
            exclude: ["README.md"]
        ),
        .target(
            name: "NexusCore",
            dependencies: [
                "NexusProtocol",
                .product(name: "SwiftProtobuf", package: "swift-protobuf"),
                .product(name: "X509", package: "swift-certificates"),
                .product(name: "SwiftASN1", package: "swift-asn1"),
            ]
        ),
        .executableTarget(name: "nexus-testserver", dependencies: ["NexusCore"]),
        .testTarget(
            name: "NexusCoreTests",
            dependencies: ["NexusCore", "NexusProtocol"]
        ),
    ]
)
