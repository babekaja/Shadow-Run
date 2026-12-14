#import <UIKit/UIKit.h>

@class SharedRunnerGame;

NS_ASSUME_NONNULL_BEGIN

@interface RunnerFilamentView : UIView
- (instancetype)initWithGame:(SharedRunnerGame *)game
                     onError:(void (^)(NSString *))onError NS_SWIFT_NAME(init(game:onError:));
@end

NS_ASSUME_NONNULL_END
