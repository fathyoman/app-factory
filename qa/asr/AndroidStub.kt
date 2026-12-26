// JVM-only stand-ins, so the app's recogniser compiles and runs outside Android unchanged.
//
// NawahAsr is the file that reads a sentence, and it lives in the app: it gets its `Context` only
// to remember where the model lives, and it never calls it. For this harness that parameter is a
// stub class, and the model directory is passed in. The same three things are true of the two types
// it imports from files that touch Android (the interface in NovaAsr.kt, Transcript in AsrGate.kt):
// their shapes are copied here, nothing else.
package android.content

class Context
