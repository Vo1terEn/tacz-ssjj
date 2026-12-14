package cn.ssjjcompat.photon;

record PhotonTarget(int framebuffer, int sceneTexture, int width, int height,
                    float jitterX, float jitterY, float scale) {}
