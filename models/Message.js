const mongoose = require('mongoose');

const messageSchema = new mongoose.Schema({
    sender: { type: String, required: true },
    receiver: { type: String, required: true },
    text: { type: String },
    fileUrl: { type: String, default: '' },
    fileType: { type: String, default: '' },
    isRead: { type: Boolean, default: false },
    readAt: { type: Date, default: null },
    isCallLog: { type: Boolean, default: false },
    callType: { type: String, default: '' }, // 'audio' | 'video'
    callStatus: { type: String, default: '' }, // 'completed' | 'missed'
    duration: { type: String, default: '' }
}, { timestamps: true });

module.exports = mongoose.model('Message', messageSchema);