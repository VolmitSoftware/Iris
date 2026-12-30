#import <Foundation/Foundation.h>
#import <Metal/Metal.h>
#include <jni.h>
#include <stdint.h>

// Per class loader. Java grants exclusive use of each set of buffers.
// Reuse shared Metal buffers and never retain a pinned JVM array across a GPU wait.
static id<MTLDevice> gpu;
static id<MTLCommandQueue> queue;
static id<MTLComputePipelineState> noise, masks, volume, surfaces, banks, channels, biomes;
static id<MTLBuffer> inputs, outputs;
#define RIVER_SLOTS 8
static id<MTLCommandQueue> riverQueue;
static id<MTLBuffer> riverInputs[RIVER_SLOTS], riverResults[RIVER_SLOTS];
static id<MTLCommandQueue> tunnelQueue;
static id<MTLComputePipelineState> tunnelFields, tunnelCells, tunnelPacket;
#define TUNNEL_SLOTS 2
static id<MTLBuffer> tunnelInputs[TUNNEL_SLOTS], tunnelLattice[TUNNEL_SLOTS], tunnelResults[TUNNEL_SLOTS];

static void fail(JNIEnv *env, NSString *msg) {
    if (!(*env)->ExceptionCheck(env)) {
        jclass type=(*env)->FindClass(env,"java/lang/IllegalStateException");
        if (type) (*env)->ThrowNew(env,type,msg.UTF8String ?: "Metal failed");
    }
}

static id<MTLComputePipelineState> pipeline(JNIEnv *env,id<MTLLibrary> lib,NSString *name) {
    id<MTLFunction> entry=[lib newFunctionWithName:name];
    if (!entry) { fail(env,[@"No Metal entry " stringByAppendingString:name]); return nil; }
    NSError *error=nil;
    id<MTLComputePipelineState> state=[gpu newComputePipelineStateWithFunction:entry error:&error];
    if (!state) fail(env,error.localizedDescription);
    return state;
}

static id<MTLLibrary> library(JNIEnv *env,jstring source) {
    const char *utf=(*env)->GetStringUTFChars(env,source,NULL);
    if (!utf) return NULL;
    NSString *text=[NSString stringWithUTF8String:utf];
    (*env)->ReleaseStringUTFChars(env,source,utf);
    MTLCompileOptions *options=[MTLCompileOptions new];
    if (@available(macOS 15.0,*)) {
        options.mathMode=MTLMathModeSafe;
        options.mathFloatingPointFunctions=MTLMathFloatingPointFunctionsPrecise;
    } else {
        options.fastMathEnabled=NO;
    }
    NSError *error=nil;
    id<MTLLibrary> lib=[gpu newLibraryWithSource:text options:options error:&error];
    if (!lib) { fail(env,error.localizedDescription); return NULL; }
    return lib;
}

#define BRIDGE(name) Java_art_arcane_iris_generation_terrain_AppleMetal_##name
JNIEXPORT jstring JNICALL BRIDGE(open)(JNIEnv *env,jclass clazz,jstring source) {
    @autoreleasepool {
        @try {
            gpu=MTLCreateSystemDefaultDevice();
            if (!gpu || !gpu.hasUnifiedMemory) { fail(env,@"No unified-memory Metal device"); return NULL; }
            id<MTLLibrary> lib=library(env,source);
            if (!lib) return NULL;
            noise=pipeline(env,lib,@"irisNoise");
            if (!noise) return NULL;
            masks=pipeline(env,lib,@"irisMasks");
            if (!masks) return NULL;
            volume=pipeline(env,lib,@"irisVolume");
            if (!volume) return NULL;
            surfaces=pipeline(env,lib,@"irisSurfaces");
            if (!surfaces) return NULL;
            queue=[gpu newCommandQueue];
            if (!queue) {fail(env,@"Cannot create the Metal queue"); return NULL;}
            return (*env)->NewStringUTF(env,gpu.name.UTF8String);
        } @catch (NSException *e) {fail(env,e.reason);return NULL;}
    }
}

static BOOL buffers(JNIEnv *env,NSUInteger src,NSUInteger dst) {
    if (!queue) {fail(env,@"Metal queue is closed");return NO;}
    if (inputs.length<src) inputs=[gpu newBufferWithLength:src options:MTLResourceStorageModeShared];
    if (outputs.length<dst) outputs=[gpu newBufferWithLength:dst options:MTLResourceStorageModeShared];
    if (!inputs || !outputs) {fail(env,@"Metal buffer allocation failed");return NO;}
    return YES;
}

static BOOL runOn(JNIEnv *env,id<MTLComputePipelineState> state,NSUInteger count,uint32_t side,uint32_t seed,
                  id<MTLCommandQueue> commands,id<MTLBuffer> input,id<MTLBuffer> output) {
    uint32_t config[2]={side,seed};
    id<MTLCommandBuffer> command=[commands commandBuffer];
    id<MTLComputeCommandEncoder> encoder=[command computeCommandEncoder];
    if (!encoder) {fail(env,@"Could not start Metal compute pass");return NO;}
    [encoder setComputePipelineState:state];
    [encoder setBuffer:input offset:0 atIndex:0];
    [encoder setBuffer:output offset:0 atIndex:1];
    [encoder setBytes:config length:sizeof(config) atIndex:2];
    NSUInteger threads=state==biomes ? 64 : MIN(state.maxTotalThreadsPerThreadgroup,state.threadExecutionWidth*4);
    [encoder dispatchThreads:MTLSizeMake(count,1,1) threadsPerThreadgroup:MTLSizeMake(threads,1,1)];
    [encoder endEncoding];
    [command commit];
    [command waitUntilCompleted];
    if (command.status!=MTLCommandBufferStatusCompleted) {
        fail(env,command.error.localizedDescription ?: @"Metal command failed");
        return NO;
    }
    return YES;
}

static BOOL run(JNIEnv *env,id<MTLComputePipelineState> state,NSUInteger count,uint32_t side,uint32_t seed) {
    return runOn(env,state,count,side,seed,queue,inputs,outputs);
}

JNIEXPORT void JNICALL BRIDGE(sample)(JNIEnv *env,jclass clazz,jint width,jint seed,
                                      jintArray axes,jfloatArray values) {
    @autoreleasepool {
        @try {
            if (!axes || !values || width<2 || width>33) {fail(env,@"Invalid Metal noise request");return;}
            jsize n=(*env)->GetArrayLength(env,axes), count=(*env)->GetArrayLength(env,values);
            int perAxis=2*(2*width+97), channels=n/perAxis;
            if (channels<1 || channels>64 || n%perAxis || count!=channels*width*width*97) {
                fail(env,@"Metal axis buffer dimensions do not agree");return;
            }
            if (!buffers(env,n*sizeof(jint),count*sizeof(jfloat))) return;
            (*env)->GetIntArrayRegion(env,axes,0,n,inputs.contents);
            if (!(*env)->ExceptionCheck(env) && run(env,noise,count,width,seed))
                (*env)->SetFloatArrayRegion(env,values,0,count,outputs.contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(project)(JNIEnv *env,jclass clazz,jint side,
                                       jfloatArray distances,jlongArray words) {
    @autoreleasepool {
        @try {
            if (!distances || !words || side<4 || side>128 || side%4) {fail(env,@"Invalid Metal tile");return;}
            int width=side/4+1;
            jsize n=(*env)->GetArrayLength(env,distances), count=(*env)->GetArrayLength(env,words);
            if (n!=width*width*97 || count!=13*side*side) {fail(env,@"Wrong mask dimensions");return;}
            if (!buffers(env,n*sizeof(jfloat),count*sizeof(jlong))) return;
            (*env)->GetFloatArrayRegion(env,distances,0,n,inputs.contents);
            if (!(*env)->ExceptionCheck(env) && run(env,masks,count,side,0))
                (*env)->SetLongArrayRegion(env,words,0,count,outputs.contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(volume)(JNIEnv *env,jclass clazz,jint words,jfloatArray data,jintArray result) {
    @autoreleasepool {
        @try {
            if (!data || !result || words<1 || words>13) {fail(env,@"Invalid volume request");return;}
            jsize n=(*env)->GetArrayLength(env,data), size=(*env)->GetArrayLength(env,result);
            if (n>131072 || size<2 || size%(2*words) || size>512*words || n<10*(size/(2*words))) {
                fail(env,@"Invalid volume dimensions");return;
            }
            if (!buffers(env,n*sizeof(jfloat),size*sizeof(jint))) return;
            (*env)->GetFloatArrayRegion(env,data,0,n,inputs.contents);
            if (!(*env)->ExceptionCheck(env) && run(env,volume,size/2,words,n))
                (*env)->SetIntArrayRegion(env,result,0,size,outputs.contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(scan)(JNIEnv *env,jclass clazz,jshortArray palette,jobjectArray sections,
                                    jint height,jintArray result) {
    @autoreleasepool {
        @try {
            if (!palette || !sections || !result || height<1 || height>2048) {fail(env,@"Invalid sections");return;}
            jsize n=(*env)->GetArrayLength(env,palette), count=(*env)->GetArrayLength(env,sections);
            jsize size=(*env)->GetArrayLength(env,result);
            if (n<1 || n>65536 || count!=(height+15)/16 || size!=256*count) {
                fail(env,@"Invalid surface dimensions");return;
            }
            if (!buffers(env,(n+4096*count)*sizeof(jshort),size*sizeof(jint))) return;
            jshort *dst=inputs.contents;
            (*env)->GetShortArrayRegion(env,palette,0,n,dst);
            if ((*env)->ExceptionCheck(env)) return;
            dst+=n;
            for (int i=0;i<count;i++,dst+=4096) {
                jshortArray rows=(jshortArray)(*env)->GetObjectArrayElement(env,sections,i);
                if ((*env)->ExceptionCheck(env)) return;
                if (rows) {
                    if ((*env)->GetArrayLength(env,rows)!=4096) {fail(env,@"Invalid section size");return;}
                    (*env)->GetShortArrayRegion(env,rows,0,4096,dst);
                    (*env)->DeleteLocalRef(env,rows);
                    if ((*env)->ExceptionCheck(env)) return;
                } else {
                    memset(dst,0,4096*sizeof(jshort));
                }
            }
            if (run(env,surfaces,size,n,height)) (*env)->SetIntArrayRegion(env,result,0,size,outputs.contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(openRivers)(JNIEnv *env,jclass clazz,jstring source) {
    @autoreleasepool {
        @try {
            id<MTLLibrary> lib=library(env,source);
            if (!lib) return;
            riverQueue=[gpu newCommandQueue];
            if (!riverQueue) {fail(env,@"Cannot create the Metal river queue");return;}
            banks=pipeline(env,lib,@"irisBanks");
            if (banks) channels=pipeline(env,lib,@"irisChannels");
            if (channels && channels.threadExecutionWidth!=32) fail(env,@"Unsupported river SIMD width");
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(survey)(JNIEnv *env,jclass clazz,jint slot,jboolean halo,jint width,jint offset,
                                      jfloatArray data,jintArray result) {
    @autoreleasepool {
        @try {
            if (slot<0 || slot>=RIVER_SLOTS || !riverQueue || !banks || !channels || !data || !result || width<1 || offset<1) {
                fail(env,@"Invalid river survey");return;
            }
            jsize n=(*env)->GetArrayLength(env,data), count=(*env)->GetArrayLength(env,result);
            if (n<1 || n>262144 || count<1 || count>262144 ||
                (halo ? (offset>=n || count%(64LL*width)) : (count!=1LL*width*offset || 2LL*(width+offset)>=n))) {
                fail(env,@"Invalid river survey dimensions");return;
            }
            NSUInteger inBytes=n*sizeof(jfloat), outBytes=count*sizeof(jint);
            if (riverInputs[slot].length<inBytes)
                riverInputs[slot]=[gpu newBufferWithLength:inBytes options:MTLResourceStorageModeShared];
            if (riverResults[slot].length<outBytes)
                riverResults[slot]=[gpu newBufferWithLength:outBytes options:MTLResourceStorageModeShared];
            if (!riverInputs[slot] || !riverResults[slot]) {fail(env,@"Metal survey allocation failed");return;}
            (*env)->GetFloatArrayRegion(env,data,0,n,riverInputs[slot].contents);
            if (!(*env)->ExceptionCheck(env) && runOn(env,halo ? channels : banks,halo ? 8*count : count,width,offset,
                    riverQueue,riverInputs[slot],riverResults[slot]))
                (*env)->SetIntArrayRegion(env,result,0,count,riverResults[slot].contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

// The chunk owns a survey slot until the command completes. Only the active
// prefixes cross JNI, even when a worker retains buffers for a tall world.
JNIEXPORT void JNICALL BRIDGE(openBiomes)(JNIEnv *env,jclass clazz,jstring source) {
    @autoreleasepool {
        @try {
            id<MTLLibrary> lib=library(env,source);
            if (!lib) return;
            biomes=pipeline(env,lib,@"irisBiomes");
            if (biomes && biomes.maxTotalThreadsPerThreadgroup<64) fail(env,@"Unsupported biome group width");
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(upscale)(JNIEnv *env,jclass clazz,jint slot,jlong seed,jintArray cells,
                                      jint count,jbyteArray result) {
    @autoreleasepool {
        @try {
            if (slot<0 || slot>=RIVER_SLOTS || !riverQueue || !biomes || !cells || !result ||
                count<=0 || count>16384 || (*env)->GetArrayLength(env,cells)<count*3 ||
                (*env)->GetArrayLength(env,result)<count*64) {
                fail(env,@"Invalid biome cells");return;
            }
            NSUInteger inBytes=count*3*sizeof(jint), outBytes=count*64;
            if (riverInputs[slot].length<inBytes)
                riverInputs[slot]=[gpu newBufferWithLength:inBytes options:MTLResourceStorageModeShared];
            if (riverResults[slot].length<outBytes)
                riverResults[slot]=[gpu newBufferWithLength:outBytes options:MTLResourceStorageModeShared];
            if (!riverInputs[slot] || !riverResults[slot]) {fail(env,@"Metal biome allocation failed");return;}
            (*env)->GetIntArrayRegion(env,cells,0,count*3,riverInputs[slot].contents);
            if (!(*env)->ExceptionCheck(env) && runOn(env,biomes,outBytes,(uint32_t)seed,(uint32_t)((uint64_t)seed>>32),
                    riverQueue,riverInputs[slot],riverResults[slot]))
                (*env)->SetByteArrayRegion(env,result,0,(jsize)outBytes,riverResults[slot].contents);
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

JNIEXPORT void JNICALL BRIDGE(openTunnels)(JNIEnv *env,jclass clazz,jstring source) {
    @autoreleasepool {
        @try {
            id<MTLLibrary> lib=library(env,source);
            if (!lib) return;
            tunnelFields=pipeline(env,lib,@"irisTunnelFields");
            if (!tunnelFields) return;
            tunnelCells=pipeline(env,lib,@"irisTunnelCells");
            if (!tunnelCells) return;
            tunnelPacket=pipeline(env,lib,@"irisTunnelPacket");
            if (!tunnelPacket) return;
            if (tunnelPacket.threadExecutionWidth!=32 || tunnelPacket.maxTotalThreadsPerThreadgroup<64) {
                fail(env,@"Unsupported Metal tunnel group size");return;
            }
            tunnelQueue=[gpu newCommandQueue];
            if (!tunnelQueue) fail(env,@"Cannot create the Metal tunnel queue");
        } @catch (NSException *e) {fail(env,e.reason);}
    }
}

// Encode both passes into a single command. Only the axis transforms and
// resulting masks cross JNI. The shared lattice stays on the GPU.
static BOOL tunnelPass(id<MTLCommandBuffer> command,id<MTLComputePipelineState> state,
                       jint slot,uint32_t side,NSUInteger count) {
    id<MTLComputeCommandEncoder> encoder=[command computeCommandEncoder];
    if (!encoder) return NO;
    [encoder setComputePipelineState:state];
    [encoder setBuffer:tunnelInputs[slot] offset:0 atIndex:0];
    [encoder setBuffer:tunnelLattice[slot] offset:0 atIndex:1];
    [encoder setBuffer:tunnelResults[slot] offset:0 atIndex:2];
    [encoder setBytes:&side length:sizeof(side) atIndex:3];
    NSUInteger threads=state==tunnelPacket ? 64 : MIN(state.maxTotalThreadsPerThreadgroup,state.threadExecutionWidth*4);
    [encoder dispatchThreads:MTLSizeMake(count,1,1) threadsPerThreadgroup:MTLSizeMake(threads,1,1)];
    [encoder endEncoding];
    return YES;
}

JNIEXPORT jlongArray JNICALL BRIDGE(carveBand)(JNIEnv *env,jclass clazz,jint slot,jint side,jintArray input,
                                           jlongArray words,jintArray offsets,jlongArray retry) {
    @autoreleasepool {
        @try {
            if (slot<0 || slot>=TUNNEL_SLOTS || !tunnelQueue || !input || (side!=32 && side!=128)) {
                fail(env,@"Invalid Metal tunnel request");return NULL;
            }
            int n=16+9*(4+2*(2*(side+1)+33)), count=side*side*32, points=(side+1)*(side+1)*33;
            BOOL pack=words==NULL;
            int groups=count/64;
            if ((*env)->GetArrayLength(env,input)!=n ||
                (pack ? !offsets || !retry || (*env)->GetArrayLength(env,offsets)!=groups ||
                        (*env)->GetArrayLength(env,retry)!=groups : (*env)->GetArrayLength(env,words)!=count+count/8)) {
                fail(env,@"Invalid Metal tunnel buffer sizes");return NULL;
            }
            NSUInteger params=n*sizeof(jint), grid=points*8*sizeof(float), masks=count*9;
            if (tunnelInputs[slot].length<params)
                tunnelInputs[slot]=[gpu newBufferWithLength:params options:MTLResourceStorageModeShared];
            if (tunnelLattice[slot].length<grid)
                tunnelLattice[slot]=[gpu newBufferWithLength:grid options:MTLResourceStorageModePrivate];
            if (tunnelResults[slot].length<masks)
                tunnelResults[slot]=[gpu newBufferWithLength:masks options:MTLResourceStorageModeShared];
            if (!tunnelInputs[slot] || !tunnelLattice[slot] || !tunnelResults[slot]) {
                fail(env,@"Metal tunnel allocation failed");return NULL;
            }
            (*env)->GetIntArrayRegion(env,input,0,n,tunnelInputs[slot].contents);
            if ((*env)->ExceptionCheck(env)) return NULL;
            // The largest packet has 8+28*groups bytes of indices plus 8 bytes per cell.
            // Even a fully carved band fits the original nine-byte-per-cell result buffer.
            if (pack) *(uint32_t *)tunnelResults[slot].contents=0;
            id<MTLCommandBuffer> command=[tunnelQueue commandBuffer];
            if (!tunnelPass(command,tunnelFields,slot,side,points) ||
                !tunnelPass(command,pack ? tunnelPacket : tunnelCells,slot,side,count)) {
                fail(env,@"Cannot encode Metal tunnel passes");return NULL;
            }
            [command commit];
            [command waitUntilCompleted];
            if (command.status!=MTLCommandBufferStatusCompleted) {
                fail(env,command.error.localizedDescription ?: @"Metal tunnel dispatch failed");return NULL;
            }
            if (!pack) {
                (*env)->SetLongArrayRegion(env,words,0,count+count/8,tunnelResults[slot].contents);
                return words;
            }
            const jint *header=tunnelResults[slot].contents;
            int used=header[0];
            if (used<0 || used>count) {fail(env,@"Invalid Metal mask count");return NULL;}
            const jlong *deferred=(const jlong *)(header+2+groups);
            (*env)->SetIntArrayRegion(env,offsets,0,groups,header+2);
            if ((*env)->ExceptionCheck(env)) return NULL;
            (*env)->SetLongArrayRegion(env,retry,0,groups,deferred);
            if ((*env)->ExceptionCheck(env)) return NULL;
            words=(*env)->NewLongArray(env,2*groups+used);
            if (words) (*env)->SetLongArrayRegion(env,words,0,2*groups+used,deferred+groups);
            return words;
        } @catch (NSException *e) {fail(env,e.reason);return NULL;}
    }
}

JNIEXPORT void JNICALL BRIDGE(close)(JNIEnv *env,jclass clazz) {
    @autoreleasepool {
        for (int i=0;i<TUNNEL_SLOTS;i++) {
            tunnelInputs[i]=nil; tunnelLattice[i]=nil; tunnelResults[i]=nil;
        }
        tunnelFields=nil; tunnelCells=nil; tunnelPacket=nil; tunnelQueue=nil;
        for (int i=0;i<RIVER_SLOTS;i++) {riverInputs[i]=nil;riverResults[i]=nil;}
        banks=nil; channels=nil; biomes=nil; riverQueue=nil;
        inputs=nil; outputs=nil; noise=nil; masks=nil; surfaces=nil; volume=nil; queue=nil; gpu=nil;
    }
}
