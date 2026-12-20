// Host-only test. No live driver calls.
#define DLP_TEST
#include <assert.h>
#include <stdio.h>
static int stage,closed,err=13,mode,changes,fail,readyCount;
static int *__errno(void){return &err;}
static int usleep(unsigned t){assert(t==2000);return 0;}
static int open(const char *s,int flags,...){
    if(!__builtin_strcmp(s,"/dev/mik!gpio")){assert(flags==0x80000);return 4;}
    assert(!__builtin_strcmp(s,"/dev/mik!iic")&&flags==0x80002);
    return fail==1?-1:3;
}
static int close(int fd){assert(fd==3||fd==4);closed++;return 0;}
static int ioctl(int,unsigned long,...);
#include "../native/dlp_read.c"
static int ioctl(int fd,unsigned long cmd,...){
    __builtin_va_list va;__builtin_va_start(va,cmd);Envelope *e=__builtin_va_arg(va,Envelope*);__builtin_va_end(va);
    assert(e->bytes==((cmd>>16)&0x3fff)&&!e->reserved);
    U32 *v=(U32*)(__UINTPTR_TYPE__)e->ptr;
    if(fd==4){
        if(cmd==0xc0082904u){assert(v[1]==94);v[0]=77;return 0;}
        assert(cmd==0xc00c2908u&&v[0]==77);
        v[1]=fail==8||(fail==9&&stage==2)?0:1;
        readyCount++;return 0;
    }
    assert(fd==3);stage++;
    if(stage==1){assert(cmd==0xc0081d04u&&v[1]==9);v[0]=fail==2?0:123;return 0;}
    assert(readyCount==3);readyCount=0;
    Transfer *p=(Transfer*)v;
    assert(p->handle==123&&p->slave==0x34&&p->addrBytes==1);
    Byte a=*(Byte*)(__UINTPTR_TYPE__)p->address,*d=(Byte*)(__UINTPTR_TYPE__)p->data;
    if(stage==2||stage==5){
        assert(cmd==0xc0201d06u&&a==0xd4&&p->length==3&&d[0]==18&&!d[1]&&!d[2]);
        return fail==3?-1:0;
    }
    if(stage==4){
        assert(cmd==0xc0201d06u&&a==0x14&&p->length==4&&d[0]==18&&d[1]==1&&!d[2]&&d[3]==1-mode);
        assert(++changes==1);
        if(fail==12)return -1;
        if(fail!=13)mode=d[3];
        return 0;
    }
    assert((stage==3||stage==6)&&cmd==0xc0281d05u&&a==18&&p->length==4&&((Read*)p)->mode==1);
    if(fail==4||(fail==14&&stage==6))return 17;
    if(fail==5)return 0;
    d[0]=fail==6?0x80:fail==7?0x54:0x14;
    d[1]=fail==10?2:1;d[2]=0;d[3]=fail==15?2:mode;
    return 0;
}
static U64 run(int value,int fault,int old,int target,int expectedWrites){
    mode=value;fail=fault;stage=changes=closed=readyCount=0;
    U64 r=old==-1?snapshot():accessMode(old,target);
    assert(changes==expectedWrites&&((r>>48)&1)==expectedWrites);
    assert(closed==(stage==0?0:fail==2?1:2));
    return r&~(1ULL<<48);
}
int main(void){
    for(int v=0;v<2;v++){
        assert(run(v,0,-1,-1,0)==0x14010000u+v);
        assert(run(v,0,v,1-v,1)==0x14010001u-v);
        assert((run(v,0,1-v,v,0)>>56)==11);
        assert((run(v,0,v,v,0)>>56)==11);
    }
    for(int f=1;f<=10;f++)
        assert((run(0,f,0,1,0)>>56)==((f==6||f==7||f==10)?5:f));
    assert((run(0,12,0,1,1)>>56)==12);
    assert(run(0,13,0,1,1)==0x14010000u);
    assert((run(0,14,0,1,1)>>56)==4);
    assert((run(0,15,0,1,0)>>56)==5);
    assert((run(0,0,0,2,0)>>56)==11);
    puts("23 simulated DLP transactions passed");
}
