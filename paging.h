#pragma once
#include "llama.h"
#include <vector>
#include <string>
#include <sys/mman.h>
#include <cstring>
#include <algorithm>
#include <unistd.h>
const std::vector<std::pair<std::string,ggml_tensor*>>& llama_internal_get_tensor_map(const llama_model*);
struct Paging {
    struct Range {
        uintptr_t a=UINTPTR_MAX,b=0;
        void advise(int action) {
            if(a<b) madvise((void*)a,b-a,action);
        }
    };
    Range layer[32];
    int stream=17;
    void init(llama_model* model){
        uintptr_t page=sysconf(_SC_PAGESIZE);
        for(auto &kv:llama_internal_get_tensor_map(model)){
            int i=-1;
            if(sscanf(kv.first.c_str(),"blk.%d.",&i)!=1||i<0||i>=32)continue;
            auto p=(uintptr_t)kv.second->data;
            auto len=ggml_nbytes(kv.second);
            if(!p||len<1024*1024)continue;
            layer[i].a=std::min(layer[i].a,p&~(page-1));
            layer[i].b=std::max(layer[i].b,(p+len+page-1)&~(page-1));
        }
        for(int i=0;i<stream;i++){
            if(layer[i].b-layer[i].a>256UL*1024*1024){stream=0;return;}
            layer[i].advise(MADV_SEQUENTIAL);
        }
    }
    static bool eval(ggml_tensor* t,bool ask,void* user){
        auto &p=*(Paging*)user;
        if(strncmp(t->name,"l_out-",6)!=0)return false;
        int i=atoi(t->name+6);
        if(ask)return i>=0&&i<32;
        if(i>=0&&i<p.stream)p.layer[i].advise(MADV_DONTNEED);
        if(i>=0&&i<32)p.layer[(i+2)%32].advise(MADV_WILLNEED);
        return true;
    }
};
