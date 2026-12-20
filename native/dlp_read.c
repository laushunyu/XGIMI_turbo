// G0054 / Android 9 / ARMv7 only. libmi3.so GetHandle 50014, Read 5016c,
// Write 502f0, ioctl_wrapper 31414. No arbitrary address/data JNI parameters.
typedef unsigned int U32;
typedef unsigned long long U64;
typedef unsigned char Byte;
typedef struct { U32 bytes, reserved; U64 ptr; } Envelope;
typedef struct { U32 handle, bus; } Bus;
typedef struct {
    U32 handle;
    unsigned short slave;
    Byte addrBytes, pad;
    U64 address;
    unsigned short length;
    Byte reserved[6];
    U64 data;
} Transfer;
typedef struct { Transfer io; U32 mode, reserved; } Read;
_Static_assert(sizeof(Envelope)==16 && sizeof(Bus)==8 && sizeof(Transfer)==32 &&
    __builtin_offsetof(Transfer,data)==24 && sizeof(Read)==40,"unexpected IIC ABI");
#ifndef DLP_TEST
_Static_assert(sizeof(void*)==4,"requires ARM32");
extern int open(const char *,int,...);
extern int close(int);
extern int ioctl(int,unsigned long,...);
extern int *__errno(void);
extern int usleep(unsigned);
#endif
#define PTR(x) ((U64)(__UINTPTR_TYPE__)(x))
static int invoke(int fd,U32 cmd,void *p) {
    Envelope env={(cmd>>16)&0x3fff,0,PTR(p)};
    return ioctl(fd,cmd,&env);
}
static U64 failure(U32 stage,int rc) {
    U32 code=rc<0?(U32)*__errno():(U32)rc;
    return ((U64)stage<<56)|((U64)(rc<0)<<55)|code;
}
// XGIMI_DLPC6540_Ready 9395d0, PlatformGpio::GPIO_GetLevel 25ba4.
// Init 93a90c: 0x1b46 + 0x7e = 0x1bc4, enum 0x53 -> GPIO 94.
// Observe only, never reconfigure its direction.
static U64 waitReady(int gpio,U32 handle,U32 stage) {
    unsigned consecutive=0;
    for(unsigned i=0;i<100;i++){
        U32 input[3]={handle,0,0};
        int rc=invoke(gpio,0xc00c2908u,input);
        if(rc)return failure(stage,rc);
        consecutive=input[1]==1?consecutive+1:0;
        if(consecutive==3)return 0;
        if(usleep(2000)<0)return failure(stage,-1);
    }
    return failure(stage,0);
}
// TI DLPU110B tables 16-2..16-4 and 19-67. Only accept destination 4,
// no busy/error, a little-endian length of 1 and a canonical boolean.
static U64 readMode(int fd,int gpio,U32 handle,U32 pin) {
    U64 result=waitReady(gpio,pin,8);
    if(result)return result;
    Byte selector=0xd4,query[3]={0x12,0,0},address=0x12;
    Byte data[4]={0xa5,0x5a,0xc3,0x7e};
    Transfer header={handle,0x34,1,0,PTR(&selector),3,{0},PTR(query)};
    Read readback={{handle,0x34,1,0,PTR(&address),4,{0},PTR(data)},1,0};
    int rc=invoke(fd,0xc0201d06u,&header);
    if(rc)return failure(3,rc);
    result=waitReady(gpio,pin,9);
    if(result)return result;
    rc=invoke(fd,0xc0281d05u,&readback);
    if(rc)return failure(4,rc);
    result=((U64)data[0]<<24)|((U64)data[1]<<16)|((U64)data[2]<<8)|data[3];
    if(data[0]!=0x14 || data[1]!=1 || data[2]!=0 || data[3]>1 ||
       readback.io.length!=4)result|=5ULL<<56;
    return result;
}
// Only borrow live handles. No light, XPR, timing, EEPROM or GPIO changes.
static U64 accessMode(int expected,int target) {
    if(!(expected==-1 && target==-1) &&
       !((expected==0 && target==1)||(expected==1 && target==0)))return failure(11,0);
    int fd=open("/dev/mik!iic",0x80002); // vendor ABI uses O_RDWR | O_CLOEXEC
    if(fd<0)return failure(1,-1);
    int gpio=-1;
    U64 result;
    Bus bus={0,9};
    int rc=invoke(fd,0xc0081d04u,&bus);
    if(rc || !bus.handle || bus.handle==~0u){result=failure(2,rc);goto done;}
    gpio=open("/dev/mik!gpio",0x80000);
    if(gpio<0){result=failure(6,-1);goto done;}
    Bus pin={0,94};
    rc=invoke(gpio,0xc0082904u,&pin);
    if(rc||!pin.handle||pin.handle==~0u){result=failure(7,rc);goto done;}
    result=readMode(fd,gpio,bus.handle,pin.handle);
    if(target<0 || result>>56)goto done;
    if((Byte)result!=expected){result|=11ULL<<56;goto done;}
    result=waitReady(gpio,pin.handle,8);
    if(result)goto done;
    // No write reply requested (bit 6 clear). Query the actual state instead.
    // Never resend on a timeout or ambiguous transport result. Keep bit 48
    // for "attempted" so the UI distinguishes preflight and readback failures.
    Byte command=0x14, payload[4]={0x12,1,0,(Byte)target};
    Transfer change={bus.handle,0x34,1,0,PTR(&command),4,{0},PTR(payload)};
    rc=invoke(fd,0xc0201d06u,&change);
    result=rc?failure(12,rc):readMode(fd,gpio,bus.handle,pin.handle);
    result|=1ULL<<48;
done:
    if(gpio>=0)close(gpio);
    close(fd);
    return result;
}
static U64 snapshot(void){return accessMode(-1,-1);}
#ifdef DLP_PROBE
extern int printf(const char*,...);
int main(void) {
    U64 v=snapshot();
    printf("stage=%u errnoFlag=%u raw=%08x\n",(U32)(v>>56),(U32)(v>>55)&1,(U32)v);
    return (int)(v>>56);
}
#elif !defined(DLP_TEST)
long long Java_local_h6_tuner_MainActivity_readDlpOnce(void *env,void *clazz) {
    (void)env;(void)clazz;
    return (long long)snapshot();
}
long long Java_local_h6_tuner_MainActivity_changeDlpMode(void *env,void *clazz,int expected,int target) {
    (void)env;(void)clazz;
    return (long long)accessMode(expected,target);
}
#endif
