public enum OrbitError: Error, Equatable {
    case missingTool, loginRequired, unavailable, invalidData, expired, timeout, invalidFile
}
