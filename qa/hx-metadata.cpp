// Checks the OMT-HX frame number and keyframe request. Run: qa/run-hx-metadata.ps1
#include <cstdio>
#include <cstring>

#include "OMTHxMetadata.h"

static int failures = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); ++failures; } } while (0)

int main() {
    omt::FrameHeader h{};
    h.dataLength = 32 + 1000;  // VideoExtHeader + payload
    const std::string meta = omt::attachSeq(h, 42);
    CHECK(meta == "<OMTHX Seq=\"42\" />");
    CHECK(h.metadataLength == meta.size() + 1);           // with the null, like libomtnet
    CHECK(h.dataLength == 32 + 1000 + h.metadataLength);  // the metadata trails the payload

    // OMT-HX's own parser needs the closing quote right after the digits.
    CHECK(omt::attachSeq(h, 18446744073709551615ull) == "<OMTHX Seq=\"18446744073709551615\" />");

    CHECK(omt::isKeyframeRequest("<OMTHX Keyframe=\"true\" />"));
    CHECK(!omt::isKeyframeRequest("<OMTSubscribe Video=\"true\" />"));
    CHECK(!omt::isKeyframeRequest("<OMTHX Seq=\"1\" />"));

    std::printf(failures ? "%d failed\n" : "all passed\n", failures);
    return failures ? 1 : 0;
}
