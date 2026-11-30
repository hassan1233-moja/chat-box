require('dotenv').config();
const express = require('express');
const http = require('http');
const { Server } = require('socket.io');
const mongoose = require('mongoose');
const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const cors = require('cors');
const multer = require('multer');
const path = require('path');
const { initializeApp, cert, getApps } = require('firebase-admin/app');
const { getMessaging } = require('firebase-admin/messaging');

// Cloudinary এবং Multer Storage Cloudinary প্যাকেজ
const cloudinary = require('cloudinary').v2;
const { CloudinaryStorage } = require('multer-storage-cloudinary');

const User = require('./models/User');
const Message = require('./models/Message');

const app = express();
const server = http.createServer(app);
const io = new Server(server);

app.use(cors());
app.use(express.json());
app.use(express.static(path.join(__dirname, 'public')));
app.use('/uploads', express.static(path.join(__dirname, 'uploads'))); // ব্যাকআপের জন্য রাখা হলো

// Firebase Admin SDK কনফিগারেশন (Base64 ডিকোডিং + Modular Imports)
let fcmMessaging = null;
try {
    const projectId = (process.env.FIREBASE_PROJECT_ID || '').trim();
    const clientEmail = (process.env.FIREBASE_CLIENT_EMAIL || '').trim();
    let rawPrivateKey = (process.env.FIREBASE_PRIVATE_KEY || '').trim();

    if (projectId && clientEmail && rawPrivateKey) {
        // শুরু বা শেষে বাড়তি কোটেশন থাকলে সরিয়ে ফেলা
        if (
            (rawPrivateKey.startsWith('"') && rawPrivateKey.endsWith('"')) ||
            (rawPrivateKey.startsWith("'") && rawPrivateKey.endsWith("'"))
        ) {
            rawPrivateKey = rawPrivateKey.slice(1, -1);
        }

        // Base64 হলে ডিকোড করা, নাহলে \n কে আসল newline-এ রূপান্তর করা
        const decodedKey = rawPrivateKey.includes('BEGIN PRIVATE KEY')
            ? rawPrivateKey.replace(/\\n/g, '\n')
            : Buffer.from(rawPrivateKey, 'base64').toString('utf8');

        const formattedPrivateKey = decodedKey.replace(/\r\n/g, '\n').trim();

        const appInstance = getApps().length === 0
            ? initializeApp({
                credential: cert({
                    projectId,
                    clientEmail,
                    privateKey: formattedPrivateKey
                })
            })
            : getApps()[0];

        fcmMessaging = getMessaging(appInstance);
        console.log('Firebase Admin SDK Initialized Successfully!');
    } else {
        console.log('Firebase Admin env variables missing or empty.');
    }
} catch (err) {
    console.error('Firebase Admin Initialization Error:', err.message);
    console.error(err.stack);
}
// Cloudinary কনফিগারেশন (.env ফাইল থেকে ভ্যালুগুলো রিড করবে)
cloudinary.config({
    cloud_name: process.env.CLOUDINARY_CLOUD_NAME,
    api_key: process.env.CLOUDINARY_API_KEY,
    api_secret: process.env.CLOUDINARY_API_SECRET
});

// Multer-এর মাধ্যমে ফাইল ও ছবি সরাসরি ক্লাউডিনারিতে পাঠানোর কনফিগারেশন
const storage = new CloudinaryStorage({
    cloudinary: cloudinary,
    params: {
        folder: 'chatex_uploads', // ক্লাউডিনারিতে যে ফোল্ডারে ফাইলগুলো জমা হবে
        allowed_formats: ['jpg', 'png', 'jpeg', 'webp', 'webm', 'mp4', 'mp3'],
        resource_type: 'auto' // ইমেজ, ভিডিও, অডিও বা যেকোনো ফাইল স্বয়ংক্রিয়ভাবে ডিটেক্ট করবে
    },
});

const upload = multer({ storage: storage });

// ডাটাবেজ কানেকশন
mongoose.connect(process.env.MONGO_URI || 'mongodb://localhost:27017/chatexDB')
    .then(() => console.log('MongoDB Connected Successfully!'))
    .catch(err => console.log('MongoDB Connection Error:', err));

// কুইক ফোন লগইন ও অটো-রেজিস্ট্রেশন রাউট
app.post('/api/auth/quick-login', async (req, res) => {
    try {
        const { phone, username } = req.body;
        if (!phone) {
            return res.status(400).json({ message: 'ফোন নম্বর দিতে হবে!' });
        }

        let user = await User.findOne({ phone });

        if (user) {
            const token = jwt.sign({ id: user._id }, 'secret_key', { expiresIn: '7d' });
            return res.json({
                needsUsername: false,
                token,
                user: { username: user.username, phone: user.phone, profilePic: user.profilePic }
            });
        } else {
            if (!username) {
                return res.json({ needsUsername: true });
            }

            user = new User({
                username,
                phone,
                password: await bcrypt.hash('nopassword123', 10)
            });
            await user.save();

            const token = jwt.sign({ id: user._id }, 'secret_key', { expiresIn: '7d' });

            return res.status(201).json({
                needsUsername: false,
                token,
                user: { username: user.username, phone: user.phone, profilePic: user.profilePic }
            });
        }
    } catch (err) {
        console.error(err.stack);
        res.status(500).json({ message: 'Server Error: ' + err.message });
    }
});

// ইউজারের FCM Token সেভ বা আপডেট করার রাউট
app.post('/api/user/fcm-token', async (req, res) => {
    try {
        const { username, phone, fcmToken } = req.body;
        if (!fcmToken || (!username && !phone)) {
            return res.status(400).json({ message: 'username/phone এবং fcmToken প্রয়োজন!' });
        }

        const query = username ? { username } : { phone };
        const user = await User.findOneAndUpdate(
            query,
            { $set: { fcmToken } },
            { new: true }
        );

        if (!user) {
            return res.status(404).json({ message: 'ইউজার পাওয়া যায়নি!' });
        }

        res.json({ success: true, message: 'FCM token saved successfully!' });
    } catch (err) {
        res.status(500).json({ message: 'Server Error: ' + err.message });
    }
});

// ৩. প্রফাইল আপডেট রাউট
app.post('/api/user/update', async (req, res) => {
    try {
        const { currentPhone, newUsername, newPhone, newProfilePic } = req.body;
        const user = await User.findOne({ phone: currentPhone });
        if (!user) return res.status(404).json({ message: 'ইউজার পাওয়া যায়নি!' });

        if (newUsername) user.username = newUsername;
        if (newPhone) user.phone = newPhone;
        if (newProfilePic !== undefined) user.profilePic = newProfilePic;

        await user.save();
        res.json({ message: 'Profile updated successfully!', user });
    } catch (err) {
        res.status(500).json({ message: 'Server Error: ' + err.message });
    }
});

// ৪. ফাইল/ছবি/ভয়েস আপলোড রাউট (Cloudinary URL রিটার্ন করবে)
app.post('/api/upload', upload.single('file'), (req, res) => {
    if (!req.file) {
        return res.status(400).json({ message: 'কোনো ফাইল আপলোড করা হয়নি!' });
    }
    const fileUrl = req.file.path;
    res.json({ fileUrl, fileType: req.file.mimetype });
});

// ইনকামিং কলের জন্য হাই-প্রায়োরিটি FCM পুশ পাঠানোর হেল্পার ফাংশন
async function sendIncomingCallPush({ targetUsername, callerName, isVideo }) {
    if (!fcmMessaging) return;

    try {
        const targetUser = await User.findOne({ username: targetUsername });
        if (!targetUser || !targetUser.fcmToken) {
            console.log(`No FCM token found for ${targetUsername}`);
            return;
        }

        const callTypeLabel = isVideo ? 'Video Call' : 'Voice Call';

        const message = {
            token: targetUser.fcmToken,
            data: {
                type: 'incoming_call',
                from: String(callerName || ''),
                to: String(targetUsername || ''),
                isVideo: String(Boolean(isVideo)),
                title: `Incoming ${callTypeLabel}`,
                body: `${callerName} is calling you...`
            },
            android: {
                priority: 'high',
                ttl: 30000,
                notification: {
                    title: `Incoming ${callTypeLabel}`,
                    body: `${callerName} is calling you...`,
                    channelId: 'chatex_calls',
                    priority: 'max',
                    defaultSound: true
                }
            }
        };

        const response = await fcmMessaging.send(message);
        console.log(`FCM call push sent to ${targetUsername}:`, response);
    } catch (err) {
        console.error(`FCM push error for ${targetUsername}:`, err.message);
        if (
            err.code === 'messaging/registration-token-not-registered' ||
            err.code === 'messaging/invalid-registration-token'
        ) {
            await User.updateOne({ username: targetUsername }, { $set: { fcmToken: '' } });
        }
    }
}

// Socket.io রিয়েল-টাইম চ্যাট ও কলিং লজিক
const activeUsers = new Map();

io.on('connection', (socket) => {
    socket.on('join_user', async (username) => {
        activeUsers.set(socket.id, username);
        updateAllFriendsList();
    });

    socket.on('save_fcm_token', async ({ username, fcmToken }) => {
        try {
            if (!username || !fcmToken) return;
            await User.findOneAndUpdate({ username }, { $set: { fcmToken } });
        } catch (err) {
            console.error('Socket save_fcm_token error:', err.message);
        }
    });

    socket.on('search_and_add_friend', async ({ currentUsername, searchPhone }) => {
        try {
            const currentUser = await User.findOne({ username: currentUsername });
            const friendToAdd = await User.findOne({ phone: searchPhone });

            if (!friendToAdd) {
                socket.emit('friend_add_response', { success: false, message: 'এই নম্বরে কোনো ইউজার পাওয়া যায়নি!' });
                return;
            }

            if (currentUser._id.toString() === friendToAdd._id.toString()) {
                socket.emit('friend_add_response', { success: false, message: 'নিজের নম্বর অ্যাড করতে পারবেন না!' });
                return;
            }

            if (currentUser.friends.includes(friendToAdd._id)) {
                socket.emit('friend_add_response', { success: false, message: 'তিনি ইতিমধ্যে আপনার ফ্রেন্ড লিস্টে আছেন!' });
                return;
            }

            currentUser.friends.push(friendToAdd._id);
            await currentUser.save();

            if (!friendToAdd.friends.includes(currentUser._id)) {
                friendToAdd.friends.push(currentUser._id);
                await friendToAdd.save();
            }

            socket.emit('friend_add_response', { success: true, message: `${friendToAdd.username} সফলভাবে ফ্রেন্ড হিসেবে যুক্ত হয়েছেন!` });
            updateAllFriendsList();
        } catch (err) {
            socket.emit('friend_add_response', { success: false, message: 'ত্রুটি ঘটেছে!' });
        }
    });

    socket.on('load_old_messages', async (data) => {
        try {
            if (!data || !data.user1 || !data.user2) return;

            const { user1, user2 } = data;
            const messages = await Message.find({
                $or: [
                    { sender: user1, receiver: user2 },
                    { sender: user2, receiver: user1 }
                ]
            }).sort({ createdAt: 1 });

            socket.emit('old_messages_loaded', messages);
        } catch (err) {
            console.log('Load message error:', err);
        }
    });

    socket.on('chat message', async (data) => {
        try {
            const newMessage = new Message({
                sender: data.sender,
                receiver: data.receiver,
                text: data.text,
                fileUrl: data.fileUrl || '',
                fileType: data.fileType || ''
            });
            await newMessage.save();

            const receiverSocketId = Array.from(activeUsers.entries()).find(([id, name]) => name === data.receiver)?.[0];
            const senderSocketId = socket.id;

            if (receiverSocketId) {
                io.to(receiverSocketId).emit('chat message', data);
            }
            io.to(senderSocketId).emit('chat message', data);
        } catch (err) {
            console.log('Message save error:', err);
        }
    });

    // কলিং সিগন্যালিং ইভেন্টসমূহ
    socket.on('call_offer', async (data) => {
        const callerName = activeUsers.get(socket.id);
        const targetSocketId = Array.from(activeUsers.entries()).find(([id, name]) => name === data.to)?.[0];

        if (targetSocketId) {
            io.to(targetSocketId).emit('incoming_call', {
                from: callerName,
                offer: data.offer,
                isVideo: data.isVideo
            });
        } else if (data.to && callerName) {
            // ইউজার সকেটে কানেক্টেড না থাকলে (অ্যাপ ব্যাকগ্রাউন্ড বা বন্ধ থাকলে) FCM পুশ পাঠাবে
            await sendIncomingCallPush({
                targetUsername: data.to,
                callerName,
                isVideo: data.isVideo
            });
        }
    });

    socket.on('call_answer', (data) => {
        const targetSocketId = Array.from(activeUsers.entries()).find(([id, name]) => name === data.to)?.[0];
        if (targetSocketId) {
            io.to(targetSocketId).emit('call_answered', { answer: data.answer });
        }
    });

    socket.on('ice_candidate', (data) => {
        const targetSocketId = Array.from(activeUsers.entries()).find(([id, name]) => name === data.to)?.[0];
        if (targetSocketId) {
            io.to(targetSocketId).emit('ice_candidate', { candidate: data.candidate });
        }
    });

    socket.on('end_call', (data) => {
        const targetSocketId = Array.from(activeUsers.entries()).find(([id, name]) => name === data.to)?.[0];
        if (targetSocketId) {
            io.to(targetSocketId).emit('end_call');
        }
    });

    socket.on('disconnect', () => {
        activeUsers.delete(socket.id);
        updateAllFriendsList();
    });
});

async function updateAllFriendsList() {
    for (let [socketId, username] of activeUsers.entries()) {
        try {
            const user = await User.findOne({ username }).populate('friends', 'username phone profilePic');
            if (user) {
                const friendsData = user.friends.map(f => ({
                    username: f.username,
                    phone: f.phone,
                    profilePic: f.profilePic || '',
                    isOnline: Array.from(activeUsers.values()).includes(f.username)
                }));
                io.to(socketId).emit('update_friend_list', friendsData);
            }
        } catch (err) {
            console.error('updateAllFriendsList error:', err.message);
        }
    }
}

const PORT = process.env.PORT || 5000;
server.listen(PORT, () => console.log(`Server running on port ${PORT}`));

