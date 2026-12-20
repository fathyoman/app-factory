/* The fork's IPA for every line on stdin, one "text<TAB>ipa" record per line.
 * Used by qa/arz/parity.py to compare what the phone's shim produces against the
 * reference front end, sentence by sentence. */
#include <cstdio>
#include <cstring>
#include <string>
extern "C" const char* arz_phonemize(const char* text, const char* dataDir);
extern "C" const char* arz_phonemize_error(void);
int main(int argc, char** argv) {
    if (argc < 2) { std::fprintf(stderr, "usage: %s <espeak-ng-data>\n", argv[0]); return 2; }
    char line[4096];
    while (std::fgets(line, sizeof line, stdin)) {
        size_t n = std::strlen(line);
        while (n && (line[n-1] == '\n' || line[n-1] == '\r')) line[--n] = 0;
        if (!n) continue;
        const char* ipa = arz_phonemize(line, argv[1]);
        std::printf("%s\t%s\n", line, ipa ? ipa : ("<" + std::string(arz_phonemize_error() ? arz_phonemize_error() : "null") + ">").c_str());
    }
    return 0;
}
