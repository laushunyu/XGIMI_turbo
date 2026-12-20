// G0054 Android 9, ARMv7. Match libmi3.so without changing window ownership.
typedef unsigned int u32;
typedef unsigned long long u64;
extern int open(const char *,int,...);
extern int close(int);
extern int ioctl(int,unsigned long,...);
extern int *__errno(void);
typedef struct { u32 bytes, reserved; u64 data; } Envelope;
typedef struct { char name[64]; u32 reserved, handle; } Window;
typedef struct { u32 handle, key; u64 input, output; } Picture;
_Static_assert(sizeof(void*)==4 && sizeof(Envelope)==16 && sizeof(Window)==72 &&
               sizeof(Picture)==24,"wrong display ABI");
static int query(int fd,u32 request,void *payload) {
    Envelope env = {(request>>16)&0x3fff,0,(u32)payload};
    int result=ioctl(fd,request,&env);
    return result<0 ? -(*__errno()) : result;
}
static unsigned status(int rc) {
    return rc<0 ? 128+((-rc)&127) : (rc>127?127:(unsigned)rc);
}
static unsigned read_param(int fd,u32 h,u32 key) {
    // Separate sentinel for an untouched output and a successful zero.
    u64 values[8]={~0ULL};
    Picture p={h,key,0,(u32)values};
    int rc=query(fd,0xc0181237u,&p);
    if(rc)return (status(rc)<<8)|255;
    u32 val=key==9?(unsigned char)values[0]:(u32)values[0];
    return val<=(key==9?1u:4u)?val:255;
}
// Low word = HD0 handle. High word = two (status,value) pairs, 9 then 12.
// On failure, low word is zero and the two upper bytes identify stage + error.
long long Java_local_h6_tuner_MainActivity_readHd0(void *env,void *klass) {
    (void)env;(void)klass;
    int fd=open("/dev/mik!disp",0x80000); // O_RDONLY | O_CLOEXEC
    if(fd<0)return (1ULL<<56)|((u64)status(-*__errno())<<48);
    Window w={"MI_DISP_HD0",0,0};
    int rc=query(fd,0xc0481209u,&w);
    u64 result;
    if(rc||!w.handle)result=(2ULL<<56)|((u64)status(rc)<<48);
    else {
        u32 a=read_param(fd,w.handle,9);
        u32 b=read_param(fd,w.handle,12);
        result=w.handle|((u64)a<<32)|((u64)b<<48);
    }
    close(fd);
    return (long long)result;
}

// libmi3.so MI_DISP_SetPictureParam (0x42ad8, 0x42c98).
// Allow explicit off even when an earlier request is waiting for video.
typedef struct { u32 handle, key; u64 input; } SetPicture;
_Static_assert(sizeof(SetPicture)==16,"wrong set ABI");
static int write_hd0(long long snapshot,int target,int restore) {
    u64 old=(u64)snapshot;
    u32 game=(old>>32)&65535, motion=old>>48;
    if(!(u32)old || game>1 || motion>4)return -1;
    if(restore){
        if(game || motion || target<1 || target>3)return -1;
    }else if((u32)target>1)return -1;
    int fd=open("/dev/mik!disp",0x80002); // O_RDWR | O_CLOEXEC
    if(fd<0)return status(-*__errno());
    Window w={"MI_DISP_HD0",0,0};
    int rc=query(fd,0xc0481209u,&w);
    int result=-1;
    if(rc)result=status(rc);
    else if(w.handle==(u32)old && read_param(fd,w.handle,12)==motion &&
            read_param(fd,w.handle,9)==game){
        unsigned char enabled=(unsigned char)target;
        u32 level=(u32)target;
        SetPicture p={w.handle,restore?12u:9u,restore?(u32)&level:(u32)&enabled};
        result=status(query(fd,0xc0101236u,&p));
    }
    close(fd);
    return result;
}
int Java_local_h6_tuner_MainActivity_setHd0Game(void *env,void *klass,long long snapshot,int target) {
    return write_hd0(snapshot,target,0);
}
int Java_local_h6_tuner_MainActivity_restoreHd0Motion(void *env,void *klass,long long snapshot,int level) {
    return write_hd0(snapshot,level,1);
}
