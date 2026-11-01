// Decode one EXBO 2019 resource to stdout, without modifying the source.
const fs = require('node:fs');
const crypto = require('node:crypto');
const cipher = crypto.createDecipheriv('aes-128-cbc',
    Buffer.from([11, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 0, 12, 13, 14, 15]),
    Buffer.from('0123456789ABCDFE'));
process.stdout.write(Buffer.concat([cipher.update(fs.readFileSync(process.argv[2])), cipher.final()]));
