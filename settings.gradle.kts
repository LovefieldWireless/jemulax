rootProject.name = "jemula-modern"

// jemula and jemula802 stay independent git repos (cloned from Lovefield
// Wireless's Bitbucket, which this project does not push to).
// This build unifies them without touching version control: Gradle just
// treats each existing directory as a subproject.
include(":kernel")
include(":engine")

project(":kernel").projectDir = file("jemula")
project(":engine").projectDir = file("jemula802")
