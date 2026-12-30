/* Reads one line of Arabic text from a file and prints the arz IPA for it.
 *
 *   arz_phon_file <espeak-ng-data> <text-file>
 *
 * The text arrives as a file, never as an argument, so nothing in it is ever part of a command line.
 * Built against the same pinned fork the app links, with the same shim (native-tts/espeak_arz.cpp).
 */
#include <cstdio>
#include <cstring>
#include <string>

extern "C" {
    const char* arz_phonemize(const char* text, const char* data);
    const char* arz_phonemize_error();
}

int main(int argc, char** argv) {
    if (argc < 3) {
        std::fprintf(stderr, "usage: %s <espeak-ng-data> <text-file>\n", argv[0]);
        return 2;
    }
    std::FILE* f = std::fopen(argv[2], "rb");
    if (f == nullptr) { std::fprintf(stderr, "cannot open %s\n", argv[2]); return 2; }
    std::string all;
    char buf[4096];
    size_t n;
    while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0) { all.append(buf, n); }
    std::fclose(f);
    while (!all.empty() && (all.back() == '\n' || all.back() == '\r' || all.back() == ' ')) { all.pop_back(); }
    const char* ipa = arz_phonemize(all.c_str(), argv[1]);
    if (ipa == nullptr) {
        std::fprintf(stderr, "FAIL: %s\n", arz_phonemize_error());
        return 1;
    }
    std::printf("%s\n", ipa);
    return 0;
}
