rootProject.name = "jemula-modern"

// The simulator's code lives under simulator/: the kernel (the DES scheduler
// and statistics) and the 802.11 engine. What a student changes lives in
// my-simulations/: the scenarios, and the algorithms (compiled as part of the
// engine). Runs write into results/.
include(":kernel")
include(":engine")

project(":kernel").projectDir = file("simulator/kernel")
project(":engine").projectDir = file("simulator/engine")
