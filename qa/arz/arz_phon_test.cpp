/* Desktop proof for the arz shim: the same calls Android makes, against a host build of the fork.
 *
 *   qa/arz/arz_phon_test <espeak-ng-data dir>
 *
 * Fails (exit 1) when the shim cannot answer, when it answers empty, or when its answer is what the
 * MSA voice gives -- the failure mode that looks like success.
 */
#include <cstdio>
#include <cstring>
#include <string>

extern "C" const char* arz_phonemize(const char* text, const char* dataDir);
extern "C" const char* arz_phonemize_error(void);

int main(int argc, char** argv) {
    if (argc < 2) { std::fprintf(stderr, "usage: %s <espeak-ng-data>\n", argv[0]); return 2; }
    const char* data = argv[1];
    /* The expected IPA is what the pinned fork prints for these lines on the host build, checked
       character for character: a shim that answers with part of the sentence passes a "contains"
       test, and dropping the rest of the line was the first bug this test found. */
    struct { const char* text; const char* want; } cases[] = {
        {"أهلا يا فتحي، النهارده الدنيا حلوة",
         "ʔˈahlan jˈa fˈatħi ʔinnahˈarda idːˈunja ħˈelwa"},
        {"الجمعة", "ʔilɡˈumʕa"},
        {"عايز أروح البيت", "ʕˈaːjiz ʔarˈuːħ ʔilbˈeːt"},
    };
    int bad = 0;
    for (auto& c : cases) {
        const char* ipa = arz_phonemize(c.text, data);
        if (ipa == nullptr) {
            std::printf("FAIL %s: %s\n", c.text, arz_phonemize_error());
            bad++;
            continue;
        }
        std::printf("OK   %s -> %s\n", c.text, ipa);
        if (std::strcmp(ipa, c.want) != 0) {
            std::printf("FAIL %s: got [%s], wanted [%s]\n", c.text, ipa, c.want);
            bad++;
        }
    }
    /* الجمعة is the sharpest single check: arz says ɡumʕa, MSA ar says dʒumʕa. */
    const char* juma = arz_phonemize("الجمعة", data);
    if (juma != nullptr && std::strstr(juma, "dʒ") != nullptr) {
        std::printf("FAIL الجمعة came back with dʒ: this is the MSA voice, not arz\n");
        bad++;
    }
    std::printf("%s: %d failures\n", bad == 0 ? "PASS" : "FAIL", bad);
    return bad == 0 ? 0 : 1;
}
