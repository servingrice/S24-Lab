#include "paging.h"
#include "ggml-cpu.h"
#include <jni.h>
#include <memory>
#include <atomic>
#include <sys/stat.h>
#include <sched.h>
using namespace std;
struct Engine {
    llama_model *model=nullptr;
    llama_context *ctx=nullptr;
    ggml_threadpool_t pool=nullptr;
    atomic<bool> cancel{false};
    Paging paging;
    vector<llama_token> cached;
    bool jp=false; int threads=6; cpu_set_t originalMask{}; bool pinned=false;
    ~Engine(){
        if(ctx){llama_detach_threadpool(ctx);llama_free(ctx);}
        if(pool)ggml_threadpool_free(pool);
        // ggml pins the calling thread too. Restore before the next model creates workers.
        if(pinned)sched_setaffinity(0,sizeof(originalMask),&originalMask);
        if(model)llama_model_free(model);
    }
    void reset(){
        cached.clear();llama_memory_clear(llama_get_memory(ctx),false);
    }
    int append(llama_token* p,int n){
        if(llama_decode(ctx,llama_batch_get_one(p,n))){
            reset();return cancel?2:-2;
        }
        cached.insert(cached.end(),p,p+n);
        return 0;
    }
};
#define API(ret,name) extern "C" JNIEXPORT ret JNICALL Java_jp_local_probe_Lab_##name
API(void,release)(JNIEnv*,jobject,jlong ptr){delete (Engine*)ptr;}
API(void,stopRun)(JNIEnv*,jobject,jlong ptr){((Engine*)ptr)->cancel=true;}
API(void,resetRun)(JNIEnv*,jobject,jlong ptr){((Engine*)ptr)->cancel=false;}
API(jint,threads)(JNIEnv*,jobject,jlong ptr){return ((Engine*)ptr)->threads;}
API(jboolean,isJP)(JNIEnv*,jobject,jlong ptr){return ((Engine*)ptr)->jp;}
API(jlong,load)(JNIEnv*,jobject,jint fd){
    try {
        static bool init=[](){llama_backend_init();return true;}();
        char magic[4];struct stat st{};
        if(fstat(fd,&st)||st.st_size<100000000||st.st_size>5400000000LL||
           pread(fd,magic,4,0)!=4 || string(magic,4)!="GGUF")return 0;
        unique_ptr<FILE,decltype(&fclose)> file(fdopen(dup(fd),"rb"),fclose);
        if(!file)return 0;
        auto e=make_unique<Engine>();
        auto p=llama_model_default_params();
        p.n_gpu_layers=0;p.use_mmap=true;
        p.use_extra_bufts=st.st_size<1900000000;
        e->model=llama_model_load_from_file_ptr(file.get(),p);
        if(!e->model)return 0;
        auto v=llama_model_get_vocab(e->model);
        char arch[64]={};llama_model_meta_val_str(e->model,"general.architecture",arch,sizeof(arch));
        e->jp=string(arch)=="llama"&&llama_vocab_n_tokens(v)==196608&&
              string(llama_vocab_get_text(v,10))=="<|start|>";
        if(!e->jp && string(arch)!="qwen3")return 0;
        auto c=llama_context_default_params();
        c.n_ctx=e->jp?1024:2048;c.n_batch=128;c.n_ubatch=128;
        int cores=sysconf(_SC_NPROCESSORS_ONLN); e->threads=std::max(1,std::min(6,cores-2)); c.n_threads=c.n_threads_batch=e->threads;c.flash_attn_type=LLAMA_FLASH_ATTN_TYPE_ENABLED;
        if(e->jp){
            c.type_k=c.type_v=GGML_TYPE_Q8_0;
            e->paging.init(e->model);c.cb_eval=Paging::eval;c.cb_eval_user_data=&e->paging;
        }
        c.abort_callback=[](void* p){return ((Engine*)p)->cancel.load(memory_order_relaxed);};
        c.abort_callback_data=e.get();
        e->ctx=llama_init_from_model(e->model,c);
        if(!e->ctx)return 0;
        auto tp=ggml_threadpool_params_default(e->threads);
        // Keep worker threads alive across decode calls. Let Android schedule if constrained.
        cpu_set_t mask;CPU_ZERO(&mask);
        if(sched_getaffinity(0,sizeof(mask),&mask)==0){
            bool ok=true;for(int i=2;i<8;i++)ok&=CPU_ISSET(i,&mask);
            if(ok && e->threads==6){e->originalMask=mask;e->pinned=true;for(int i=2;i<8;i++)tp.cpumask[i]=true;tp.strict_cpu=true;}
        }
        tp.poll=e->jp?5:25;
        e->pool=ggml_threadpool_new(&tp);
        if(e->pool)llama_attach_threadpool(e->ctx,e->pool,nullptr);
        return (jlong)e.release();
    } catch(...){return 0;}
}
API(jint,run)(JNIEnv* j,jobject self,jlong ptr,jbyteArray input,jint limit,jboolean fresh){
    auto e=(Engine*)ptr;
    try{
        auto v=llama_model_get_vocab(e->model);
        auto ctx=e->ctx;
        auto cls=j->GetObjectClass(self);
        auto emit=j->GetMethodID(cls,"emit","([BI)V");
        if(!emit)return -2;
        string text(j->GetArrayLength(input),0);
        j->GetByteArrayRegion(input,0,text.size(),(jbyte*)text.data());
        int cap=llama_n_ctx(ctx);
        vector<llama_token> tok(cap);
        int n=llama_tokenize(v,text.data(),text.size(),tok.data(),cap,true,true);
        if(n<=0 || n+limit>cap)return -1;
        // Keep only the exact token prefix; re-evaluate at least one token for fresh logits.
        int same=0;
        if(!fresh)while(same<n-1&&same<(int)e->cached.size()&&tok[same]==e->cached[same])same++;
        if(!same||!llama_memory_seq_rm(llama_get_memory(ctx),0,same,-1)){
            e->reset();same=0;
        }else e->cached.resize(same);
        for(int i=same;i<n;i+=128){
            if(e->cancel)return 2;
            int rc=e->append(tok.data()+i,min(128,n-i));if(rc)return rc;
        }
        unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(),llama_sampler_free);
        string reply;
        for(int i=1;i<=limit;i++){
            if(e->cancel)return 2;
            auto t=llama_sampler_sample(sampler.get(),ctx,-1);
            if(llama_vocab_is_eog(v,t)||(e->jp&&(t==11||t==10||t==9||t==13)))return 0;
            char piece[4096];
            int len=llama_token_to_piece(v,t,piece,sizeof(piece),0,false);
            if(len<0)return -2;
            reply.append(piece,len);
            auto out=j->NewByteArray(reply.size());
            if(!out)return -2;
            j->SetByteArrayRegion(out,0,reply.size(),(const jbyte*)reply.data());
            j->CallVoidMethod(self,emit,out,i);
            j->DeleteLocalRef(out);
            if(j->ExceptionCheck())return -2;
            if(i<limit){int rc=e->append(&t,1);if(rc)return rc;}
        }
        return 1;
    }catch(...){e->reset();return -2;}
}


