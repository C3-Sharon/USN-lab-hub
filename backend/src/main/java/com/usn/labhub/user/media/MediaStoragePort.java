package com.usn.labhub.user.media;

import java.io.InputStream;

public interface MediaStoragePort {
    StagedMedia stage(InputStream source);
    StagedMedia stage(InputStream source, long maxBytes);
    CommittedMedia commit(StagedMedia staged, MediaUploadDescriptor descriptor);
    CommittedMedia commitRaw(StagedMedia staged, MediaUploadDescriptor descriptor);
    InputStream open(String objectKey);
    void rollbackNewObject(CommittedMedia committed);
}
