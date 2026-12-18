/* Host-only wrapper for pinned voclib, no Android or file I/O. */
#include <stdlib.h>
#define VOCLIB_IMPLEMENTATION
#include "voclib.h"
int shubab_voclib_render(const float *carrier, const float *modulator, float *out,
        unsigned int frames, unsigned int rate, unsigned char bands,
        unsigned char filters, float reaction, unsigned int block) {
    if (!carrier || !modulator || !out || !frames || !block) return 0;
    voclib_instance *v = calloc(1, sizeof(*v));
    if (!v) return 0;
    int ok = voclib_initialize(v,bands,filters,rate,1) &&
             voclib_set_reaction_time(v,reaction);
    for (unsigned int pos=0;ok && pos<frames;) {
        unsigned int n=frames-pos; if (n>block) n=block;
        ok=voclib_process(v,carrier+pos,modulator+pos,out+pos,n);
        pos+=n;
    }
    free(v);
    return ok;
}
