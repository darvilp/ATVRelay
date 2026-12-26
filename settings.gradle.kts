pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google { content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com.google.android.*"); includeGroupByRegex("com.android.*"); includeGroup("com.google.testing.platform") } }; mavenCentral() } }
rootProject.name = "ATVRelay"
include(":tv", ":phone", ":protocol")
