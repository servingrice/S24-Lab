#include "paging.h"
#include "ggml-cpu.h"
#include <cstdio>
#include <cstdlib>
#include <chrono>
#include <sys/resource.h>
#include <sched.h>
#include <unistd.h>
#include <vector>
#include <string>
#include <sys/mman.h>
#include <cstring>
using namespace std;
double now(){return chrono::duration<double>(chrono::steady_clock::now().time_since_epoch()).count();}
int main(int argc,char** argv){
 if(argc<5)return 1;
 setbuf(stdout,nullptr);
 llama_log_set([](ggml_log_level l,const char*s,void*){if(l>=GGML_LOG_LEVEL_ERROR)fputs(s,stderr);},nullptr);
 llama_backend_init();
 bool big=strstr(argv[1],"jp");
 auto p=llama_model_default_params();p.use_extra_bufts=atoi(argv[2]);p.n_gpu_layers=0;
 double b=now();
 auto m=llama_model_load_from_file(argv[1],p);
 if(!m)return 2;
 auto v=llama_model_get_vocab(m);
 auto c=llama_context_default_params();c.n_ctx=1024;c.n_batch=128;c.n_ubatch=128;c.n_threads=5;c.n_threads_batch=6;
 c.flash_attn_type=LLAMA_FLASH_ATTN_TYPE_ENABLED;
 if(big){c.type_k=GGML_TYPE_Q8_0;c.type_v=GGML_TYPE_Q8_0;}
 Paging pager; if(big){pager.init(m);c.cb_eval=Paging::eval;c.cb_eval_user_data=&pager;} auto ctx=llama_init_from_model(m,c);
 if(!ctx)return 3;
 printf("load %.2f  model %s\n",now()-b,argv[1]);
 string text=big?"<|start|>user<|message|>友達から「明日ひま？ラーメン食べに行かない？」と来た。行けるとカジュアルに一言で返して。<|end|><|start|>assistant<|channel|>final<|message|>":"<|im_start|>user\n京都を日帰りで旅行する友達に、朝から夜までのおすすめの過ごし方を日本語で200文字ほどで紹介して。<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n";
 vector<int> tok(1024);
 int n=llama_tokenize(v,text.data(),text.size(),tok.data(),1024,true,true);
 auto s=llama_sampler_init_greedy();
 int lim=atoi(argv[3]);
 for(int k=4;k<argc;k++){
    int threads=atoi(argv[k]);
    cpu_set_t mask;CPU_ZERO(&mask);for(int i=(threads<0?2:0);i<8;i++)CPU_SET(i,&mask);
    sched_setaffinity(0,sizeof(mask),&mask);
    llama_set_n_threads(ctx,abs(threads),abs(threads));
    auto par=ggml_threadpool_params_default(abs(threads)); if(threads<0){par.strict_cpu=true;for(int id: {2,3,4,7})par.cpumask[id]=true;if(threads<=-5)par.cpumask[5]=true;if(threads<=-6)par.cpumask[6]=true;} auto pool=ggml_threadpool_new(&par); llama_attach_threadpool(ctx,pool,nullptr); llama_memory_clear(llama_get_memory(ctx),false);
    double a=now();struct rusage r0,r1;getrusage(RUSAGE_SELF,&r0);
    if(llama_decode(ctx,llama_batch_get_one(tok.data(),n)))return 4;
    double f=now();printf("%d T, %d in, prefill %.2f. ",threads,n,f-a);
    for(int i=0;i<lim;i++){
        int t=llama_sampler_sample(s,ctx,-1);char buf[4096];
        int l=llama_token_to_piece(v,t,buf,sizeof(buf),0,true);
        if(l>0)fwrite(buf,1,l,stdout);
        if(llama_decode(ctx,llama_batch_get_one(&t,1)))return 5;
    }
    getrusage(RUSAGE_SELF,&r1);printf("\n%.2f tok/s | %.2f s | %ld major %ld minor faults | %ld MB\n",lim/(now()-f),now()-f,r1.ru_majflt-r0.ru_majflt,r1.ru_minflt-r0.ru_minflt,r1.ru_maxrss/1024);llama_detach_threadpool(ctx);ggml_threadpool_free(pool);
 }
 llama_sampler_free(s);llama_free(ctx);llama_model_free(m);
}


